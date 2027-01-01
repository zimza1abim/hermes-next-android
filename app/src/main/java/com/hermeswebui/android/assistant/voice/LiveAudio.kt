package com.hermeswebui.android.assistant.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The microphone and the speaker of a call.
 *
 * Input is 16 kHz mono PCM sent in 20 ms slices (the size the plan asks for); output is the 24 kHz PCM
 * the server returns, written as it arrives. Echo cancellation, noise suppression and gain control come
 * from the device, which is what keeps the bot from hearing itself on a loudspeaker.
 */
class LiveAudio(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var record: AudioRecord? = null
    private var micThread: Thread? = null
    private val micRunning = AtomicBoolean(false)

    @Volatile
    private var track: AudioTrack? = null
    private var playThread: Thread? = null
    /** Sound waiting to be played, and the flush count it was queued under. */
    private class Chunk(val pcm: ByteArray, val flush: Int)
    private val playQueue = LinkedBlockingDeque<Chunk>()
    private val playRunning = AtomicBoolean(false)

    private val effects = mutableListOf<Any>()
    private var focusRequest: AudioFocusRequest? = null

    @Volatile
    private var lastAmplitude = 0f

    // ── 재생 엔벨로프와 재생 위치 ─────────────────────────────
    private val envLock = Any()
    /** 20ms 창 엔벨로프: 창 끝 프레임(플러시 이후 누적, 원본 24kHz) → RMS. 원형 버퍼. */
    private val envEnd = LongArray(ENV_SLOTS)
    private val envVal = FloatArray(ENV_SLOTS)
    private var envHead = 0
    private var envCount = 0
    /** 플러시 이후 큐에 넣은 총 프레임. CaptionTimeline의 기준점이 된다. */
    @Volatile
    private var enqueued = 0L
    /** 마지막 flush 직후의 playbackHeadPosition. */
    @Volatile
    private var headOffset = 0L
    /** Bumped by every flush; the play thread drops what is left of a chunk queued before the bump. */
    private val flushes = java.util.concurrent.atomic.AtomicInteger()

    /** What this instance changed on the phone, so [release] undoes that and nothing another one set. */
    private var routed = false
    private var wantSpeaker = true
    private var deviceWatch: AudioDeviceCallback? = null

    /** 1.0 is the model's own pace. Applied to the player, not the request: the server accepted a
     *  `speed` field but a measured 0.8 vs 1.5 changed the duration by 8%, i.e. it is ignored. */
    @Volatile
    private var speed = 1f

    /** True when the app may record; the call screen shows the reason when it may not. */
    fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Requesting audio focus now keeps the call from talking over music; losing it pauses the call. */
    fun requestFocus(onLost: (permanent: Boolean) -> Unit, onRegained: () -> Unit): Boolean {
        // A reconnect asks again, and the request the call already has goes on standing: giving it up during a
        // phone call would also give up being told when that call is over.
        if (focusRequest != null) return true
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    // LOSS means something took audio for good (a call kept it); TRANSIENT comes back.
                    AudioManager.AUDIOFOCUS_LOSS -> onLost(true)
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onLost(false)
                    // CAN_DUCK is a navigation prompt or a chime over the call: stopping for it threw away
                    // the rest of the bot's sentence and deafened the call, so the call talks on.
                    AudioManager.AUDIOFOCUS_GAIN -> onRegained()
                }
            }, Handler(Looper.getMainLooper()))
            .build()
        focusRequest = request
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    /** Headset, speaker or earpiece. [speaker] only chooses between the phone's own two; a headset always wins. */
    fun route(speaker: Boolean) {
        wantSpeaker = speaker
        routed = true
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        applyRoute()
        if (deviceWatch != null) return
        // A headset that is plugged in or walks out of range mid-call moves the call with it. Android does
        // not do that by itself once a device was named.
        deviceWatch = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = applyRoute()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = applyRoute()
        }.also { runCatching { audioManager.registerAudioDeviceCallback(it, Handler(Looper.getMainLooper())) } }
    }

    private fun applyRoute() {
        if (!routed) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // isSpeakerphoneOn is deprecated and does not move a Bluetooth headset into the call; the
            // communication device does.
            val devices = runCatching { audioManager.availableCommunicationDevices }.getOrDefault(emptyList())
            val wanted = preferredDevice(devices.map { it.type }, wantSpeaker) ?: return
            val device = devices[wanted]
            if (runCatching { audioManager.communicationDevice?.id }.getOrNull() == device.id) return
            runCatching { audioManager.setCommunicationDevice(device) }
        } else {
            val outputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type } }.getOrDefault(emptyList())
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = wantSpeaker && outputs.none { it in HEADSETS }
        }
    }

    /** Returns false when the device refuses the recorder; a call that cannot listen must say so. */
    fun startMicrophone(onDead: () -> Unit = {}, onChunk: (ByteArray) -> Unit): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED) return false
        if (micRunning.get()) return true
        var allocated: AudioRecord? = null
        try {
            val minBuffer = AudioRecord.getMinBufferSize(
                LiveProtocol.INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val bufferSize = max(minBuffer, CHUNK_BYTES * 4)
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                LiveProtocol.INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
            allocated = recorder
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return false
            }
            enableDeviceEffects(recorder.audioSessionId)
            record = recorder
            recorder.startRecording()
            micRunning.set(true)
            micThread = Thread({
                val chunk = ByteArray(CHUNK_BYTES)
                var errors = 0
                while (micRunning.get()) {
                    val read = try {
                        recorder.read(chunk, 0, chunk.size)
                    } catch (dead: IllegalStateException) {
                        break
                    }
                    if (read < 0) {
                        // A recorder that keeps failing is gone (unplugged, taken); spinning on it would burn
                        // a core for the rest of the call.
                        if (++errors > 20) break else continue
                    }
                    if (read == 0) continue
                    errors = 0
                    if (read == chunk.size) lastAmplitude = rms(chunk)
                    onChunk(chunk.copyOf(read))
                }
                // Still meant to be running: the recorder died under the call. Left unsaid, the call would
                // look connected and never hear anything again.
                if (micRunning.compareAndSet(true, false)) onDead()
            }, "hermes-voice-mic").apply { isDaemon = true; start() }
            return true
        } catch (failure: RuntimeException) {
            // SecurityException / IllegalStateException / IllegalArgumentException.
            micRunning.set(false)
            runCatching { allocated?.stop() }
            runCatching { allocated?.release() }
            record = null
            releaseDeviceEffects()
            return false
        }
    }

    fun stopMicrophone() {
        micRunning.set(false)
        // stop() unblocks a pending read, so the join is short and the main thread is not parked.
        record?.let { runCatching { it.stop() } }
        micThread?.join(200)
        micThread?.interrupt()
        micThread = null
        record?.let { runCatching { it.release() } }
        record = null
        releaseDeviceEffects()
    }

    /** Time-stretches playback (pitch kept) so a chosen speed is audible without asking the server. */
    fun setSpeed(newSpeed: Float) {
        val clamped = newSpeed.coerceIn(0.5f, 2f)
        if (clamped == speed) return
        speed = clamped
        track?.let { applySpeed(it) }
    }

    private fun applySpeed(track: AudioTrack) {
        runCatching {
            track.playbackParams = track.playbackParams.setSpeed(speed).setPitch(1f)
        }
    }

    /** Writes the chunk as soon as it is taken from the queue: the first audio starts playing at once. */
    fun play(pcm: ByteArray) {
        if (!ensureTrack()) return
        // 20ms 창마다 RMS를 남긴다: 화면은 "지금 스피커에서 나오는 소리"를 이 값으로 안다.
        synchronized(envLock) {
            var from = 0
            while (from < pcm.size) {
                val to = minOf(pcm.size, from + ENV_WINDOW_BYTES)
                enqueued += (to - from) / 2
                envEnd[envHead] = enqueued
                envVal[envHead] = rms(pcm, from, to)
                envHead = (envHead + 1) % ENV_SLOTS
                envCount = minOf(envCount + 1, ENV_SLOTS)
                from = to
            }
        }
        playQueue.addLast(Chunk(pcm, flushes.get()))
    }

    /** Interruption: the queue is emptied now, and what is already buffered in the track is flushed. */
    fun stopPlayback() {
        flushes.incrementAndGet()
        playQueue.clear()
        track?.let {
            runCatching { it.pause() }
            runCatching { it.flush() }
            // flush 뒤 head가 0으로 리셋되든 아니든, 지금 값을 기준점으로 잡으면 둘 다 맞는다.
            headOffset = runCatching { it.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(0L)
            runCatching { it.play() }
        }
        forgetPlayed()
    }

    /** The counters start over with the queue; every reader compares them with the player's own position. */
    private fun forgetPlayed() = synchronized(envLock) { enqueued = 0; envCount = 0; envHead = 0 }

    /** 플러시 이후 실제로 스피커로 나간 프레임 수(원본 레이트 기준, 배속과 무관). */
    fun playedFrames(): Long {
        val t = track ?: return 0L
        return safePlayedFrames({ t.playbackHeadPosition }, headOffset, enqueued)
    }

    fun enqueuedFrames(): Long = enqueued

    /** 지금 들리고 있는 20ms 창의 RMS. 아무것도 안 나오면 0. */
    fun playbackLevel(): Float {
        val played = playedFrames()
        synchronized(envLock) {
            if (envCount == 0 || played >= enqueued) return 0f
            val start = (envHead - envCount + ENV_SLOTS) % ENV_SLOTS
            val at = firstAfter(played, envCount) { envEnd[(start + it) % ENV_SLOTS] }
            return if (at < envCount) envVal[(start + at) % ENV_SLOTS] else 0f
        }
    }

    /** Nothing is playing or queued. */
    fun playbackIdle(): Boolean = playQueue.isEmpty() && playedFrames() >= enqueuedFrames()

    fun amplitude(): Float = lastAmplitude

    fun release() {
        stopMicrophone()
        flushes.incrementAndGet()
        playRunning.set(false)
        playQueue.clear()
        val currentTrack = track
        track = null
        releaseTrackSequence(
            stopTrack = { currentTrack?.let { runCatching { it.stop() } } },
            joinPlayThread = {
                playThread?.interrupt()
                playThread?.join(300)
                playThread = null
            },
            releaseTrack = { currentTrack?.let { runCatching { it.release() } } },
            clearDevice = ::unroute,
        )
        // The next call plays through a new track that counts from zero. Keeping this call's numbers left
        // the next one "speaking" for good, with captions that never moved.
        forgetPlayed()
        headOffset = 0L
        abandonFocus()
    }

    /** Hands the phone's audio back, if this instance took it: a voice preview must not end a running call's route. */
    private fun unroute() {
        if (!routed) return
        routed = false
        deviceWatch?.let { watch -> runCatching { audioManager.unregisterAudioDeviceCallback(watch) } }
        deviceWatch = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { audioManager.clearCommunicationDevice() }
        else {
            @Suppress("DEPRECATION")
            runCatching { audioManager.isSpeakerphoneOn = false }
        }
        runCatching { audioManager.mode = AudioManager.MODE_NORMAL }
    }

    private fun ensureTrack(): Boolean {
        if (track == null) {
            var allocated: AudioTrack? = null
            try {
                val minBuffer = AudioTrack.getMinBufferSize(
                    LiveProtocol.OUTPUT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                val built = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                    .setAudioFormat(AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(LiveProtocol.OUTPUT_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    // Twice the minimum: a track refuses a speed its buffer is too small for, and the fastest is 2x.
                    .setBufferSizeInBytes(max(minBuffer * 2, CHUNK_BYTES * 4))
                    .build()
                allocated = built
                if (built.state != AudioTrack.STATE_INITIALIZED) {
                    runCatching { built.release() }
                    return false
                }
                // Sound starts once the usual amount is there, not once the larger buffer is full.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && minBuffer > 0) {
                    runCatching { built.setStartThresholdInFrames(max(1, minBuffer / 2)) }
                }
                built.play()
                applySpeed(built)
                track = built
            } catch (_: RuntimeException) {
                runCatching { allocated?.stop() }
                runCatching { allocated?.release() }
                track = null
                return false
            }
        }
        if (playRunning.get()) return true
        playRunning.set(true)
        playThread = Thread({
            while (playRunning.get()) {
                // poll, not take: a thread parked on take() outlives the call and never sees the flag,
                // which is how a call leaks a thread each time.
                val next = try {
                    playQueue.poll(200, TimeUnit.MILLISECONDS)
                } catch (interrupted: InterruptedException) {
                    return@Thread
                } ?: continue
                val chunk = next.pcm
                track?.let { live ->
                    val playing = runCatching { live.playState == AudioTrack.PLAYSTATE_PLAYING }.getOrDefault(false)
                    if (!playing) runCatching { live.play() }
                    var offset = 0
                    // In 20 ms pieces, so an interruption drops the rest of this chunk instead of playing its tail.
                    while (offset < chunk.size && playRunning.get() && flushes.get() == next.flush) {
                        val written = runCatching { live.write(chunk, offset, min(ENV_WINDOW_BYTES, chunk.size - offset)) }.getOrDefault(-1)
                        if (written <= 0) break
                        offset += written
                    }
                }
            }
        }, "hermes-voice-play").apply { isDaemon = true; start() }
        return true
    }

    private fun enableDeviceEffects(sessionId: Int) {
        if (AcousticEchoCanceler.isAvailable()) {
            AcousticEchoCanceler.create(sessionId)?.also { it.enabled = true; effects += it }
        }
        if (NoiseSuppressor.isAvailable()) {
            NoiseSuppressor.create(sessionId)?.also { it.enabled = true; effects += it }
        }
        if (AutomaticGainControl.isAvailable()) {
            AutomaticGainControl.create(sessionId)?.also { it.enabled = true; effects += it }
        }
    }

    private fun releaseDeviceEffects() {
        effects.forEach { effect ->
            when (effect) {
                is AcousticEchoCanceler -> runCatching { effect.enabled = false; effect.release() }
                is NoiseSuppressor -> runCatching { effect.enabled = false; effect.release() }
                is AutomaticGainControl -> runCatching { effect.enabled = false; effect.release() }
            }
        }
        effects.clear()
    }

    private fun rms(chunk: ByteArray): Float = rms(chunk, 0, chunk.size)

    private fun rms(chunk: ByteArray, from: Int, to: Int): Float {
        var sum = 0.0
        var count = 0
        var i = from
        while (i + 1 < to) {
            val sample = ((chunk[i + 1].toInt() shl 8) or (chunk[i].toInt() and 0xFF)).toShort().toInt()
            sum += sample.toDouble() * sample
            count++
            i += 2
        }
        if (count == 0) return 0f
        val rms = sqrt(sum / count) / Short.MAX_VALUE
        return min(1.0, max(0.0, rms)).toFloat()
    }

    companion object {
        /** The first of [count] windows that ends after [played]; [count] when none does. They end one after another, so halving finds it: it is asked every frame. */
        internal inline fun firstAfter(played: Long, count: Int, end: (Int) -> Long): Int {
            var low = 0
            var high = count
            while (low < high) {
                val middle = (low + high) ushr 1
                if (end(middle) > played) high = middle else low = middle + 1
            }
            return low
        }

        /** 20 ms at 16 kHz mono, 16-bit. */
        const val CHUNK_BYTES = 640

        /** 재생 엔벨로프 창: 20ms × 24kHz × 2바이트. */
        const val ENV_WINDOW_BYTES = 960

        /** 링 크기: 20ms × 4096 ≈ 82초. 봇 한 턴은 이보다 짧다. */
        const val ENV_SLOTS = 4096

        /** What people wear on their ears, best first; any of them is where a call belongs. */
        private val HEADSETS = listOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )

        /** Which of the [available] device types a call should use, as an index; null when none fits. */
        internal fun preferredDevice(available: List<Int>, speaker: Boolean): Int? {
            val wanted = HEADSETS + if (speaker) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            return wanted.firstNotNullOfOrNull { type -> available.indexOf(type).takeIf { it >= 0 } }
        }

        internal fun safePlayedFrames(headProvider: () -> Int, headOffset: Long, enqueued: Long): Long {
            val head = runCatching { headProvider().toLong() and 0xFFFFFFFFL }.getOrElse { return 0L }
            return (head - headOffset).coerceIn(0L, enqueued.coerceAtLeast(0L))
        }

        internal fun releaseTrackSequence(
            stopTrack: () -> Unit,
            joinPlayThread: () -> Unit,
            releaseTrack: () -> Unit,
            clearDevice: () -> Unit,
        ) {
            stopTrack()
            joinPlayThread()
            releaseTrack()
            clearDevice()
        }
    }
}
