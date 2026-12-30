package com.hermeswebui.android.assistant.voice

import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** One [LiveAudio] serves every call of the process, so each call must start from nothing the last one left. */
@RunWith(AndroidJUnit4::class)
class LiveAudioInstrumentationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val audio = LiveAudio(context)

    /** 100 ms of silence at the output rate. */
    private val silence = ByteArray(LiveProtocol.OUTPUT_SAMPLE_RATE / 10 * 2)
    private val frames = (silence.size / 2).toLong()

    @After
    fun tearDown() = audio.release()

    @Test
    fun secondCallCountsItsOwnSoundOnly() {
        audio.play(silence)
        audio.play(silence)
        assertThat(audio.enqueuedFrames()).isEqualTo(2 * frames)

        audio.release()
        assertThat(audio.enqueuedFrames()).isEqualTo(0)
        assertThat(audio.playbackIdle()).isTrue()

        // Kept from the first call, the count could never be reached: the call stayed "speaking" for good.
        audio.play(silence)
        assertThat(audio.enqueuedFrames()).isEqualTo(frames)
    }

    @Test
    fun aPreviewDoesNotEndTheRouteOfARunningCall() {
        audio.route(speaker = true)
        assertThat(manager.mode).isEqualTo(AudioManager.MODE_IN_COMMUNICATION)

        val preview = LiveAudio(context)
        preview.play(silence)
        preview.release()
        assertThat(manager.mode).isEqualTo(AudioManager.MODE_IN_COMMUNICATION)

        audio.release()
        assertThat(manager.mode).isEqualTo(AudioManager.MODE_NORMAL)
    }
}
