package com.hermeswebui.android.assistant.voice

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * 미리 듣기: the chosen voice and tone say one short sentence, over the same live pipeline a call uses,
 * then close. Nothing is stored and the call screen is not involved.
 */
class VoicePreview(context: Context, private val key: GeminiKey) {

    private val handler = Handler(Looper.getMainLooper())
    private val audio = LiveAudio(context)
    private var socket: LiveSocket? = null
    private var previewing = false
    private var timeoutRunnable: Runnable? = null
    private var drainRunnable: Runnable? = null

    val SENTENCE: String = "안녕, 나야. 오늘 하루도 정말 고생 많았어. 잠깐 쉬어 가자."

    fun isPlaying(): Boolean = previewing

    /** [onDone] receives null on success, or the reason it could not play. */
    fun play(settings: VoiceSettings, botName: String?, onDone: (String?) -> Unit) {
        stop()
        val apiKey = key.get()
        if (apiKey == null) {
            onDone("Gemini 키가 없어요. 키를 먼저 넣어 주세요.")
            return
        }
        if (LiveController.running() != null) {
            onDone("통화 중에는 미리 들을 수 없어요. 고른 목소리는 다음 통화부터 써요.")
            return
        }
        previewing = true
        audio.setSpeed(settings.speed)
        val config = LiveSetup(
            model = settings.model,
            speed = settings.speed,
            voice = settings.voiceFor(botName),
            instructions = PersonaBuilder.instructionsFor(botName, null, settings),
            handOff = false,
            sessionResumption = false,
            contextWindowCompression = false,
        )
        val timeout = Runnable {
            if (previewing) finish(onDone, "미리듣기 응답 시간이 초과됐어요.")
        }
        timeoutRunnable = timeout
        handler.postDelayed(timeout, PREVIEW_TIMEOUT_MS)
        socket = LiveSocket(
            onOpened = { socket?.send(LiveProtocol.setup(config)) },
            onText = { text ->
                LiveProtocol.parse(text).forEach { event ->
                    when (event) {
                        LiveEvent.SetupComplete -> socket?.send(LiveProtocol.textTurn("다음 문장만 그대로 읽어 줘: $SENTENCE"))
                        is LiveEvent.Audio -> audio.play(event.pcm)
                        LiveEvent.TurnComplete -> finish(onDone, null)
                        else -> Unit
                    }
                }
            },
            onClosed = { reason -> if (previewing) finish(onDone, LiveClose.of(reason).notice) },
        ).also { it.connect(GeminiKey.endpoint(apiKey)) }
    }

    fun stop() {
        previewing = false
        cancelTimers()
        socket?.close()
        socket = null
        audio.release()
    }

    private fun finish(onDone: (String?) -> Unit, reason: String?) {
        if (!previewing) return
        previewing = false
        timeoutRunnable?.let(handler::removeCallbacks)
        timeoutRunnable = null
        socket?.close()
        socket = null
        // Wait briefly for buffered playback to drain so the last word is not cut, then release audio.
        scheduleDrainRelease(attemptsRemaining = MAX_DRAIN_CHECKS)
        onDone(reason)
    }

    private fun scheduleDrainRelease(attemptsRemaining: Int) {
        drainRunnable?.let(handler::removeCallbacks)
        if (audio.playbackIdle() || attemptsRemaining <= 0) {
            drainRunnable = null
            audio.release()
            return
        }
        val check = Runnable {
            if (!previewing) scheduleDrainRelease(attemptsRemaining - 1)
        }
        drainRunnable = check
        handler.postDelayed(check, DRAIN_POLL_MS)
    }

    private fun cancelTimers() {
        timeoutRunnable?.let(handler::removeCallbacks)
        timeoutRunnable = null
        drainRunnable?.let(handler::removeCallbacks)
        drainRunnable = null
    }

    companion object {
        internal const val PREVIEW_TIMEOUT_MS = 15_000L
        internal const val DRAIN_POLL_MS = 100L
        internal const val MAX_DRAIN_CHECKS = 50
    }
}
