package com.hermeswebui.android.assistant.voice

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LiveAudioTest {

    @Test
    fun `releaseTrackSequence enforces stop before join before release before clearDevice`() {
        val order = mutableListOf<String>()
        LiveAudio.releaseTrackSequence(
            stopTrack = { order += "stop" },
            joinPlayThread = { order += "join" },
            releaseTrack = { order += "release" },
            clearDevice = { order += "clearDevice" },
        )
        assertThat(order).containsExactly("stop", "join", "release", "clearDevice").inOrder()
    }

    @Test
    fun `releaseTrackSequence completes release and clearDevice when guarded stop or join fails`() {
        val order = mutableListOf<String>()
        LiveAudio.releaseTrackSequence(
            stopTrack = {
                order += "stop"
                runCatching { throw IllegalStateException("already stopped") }
            },
            joinPlayThread = {
                order += "join"
                runCatching { throw InterruptedException("interrupted") }
            },
            releaseTrack = { order += "release" },
            clearDevice = { order += "clearDevice" },
        )
        assertThat(order).containsExactly("stop", "join", "release", "clearDevice").inOrder()
    }

    @Test
    fun `double releaseTrackSequence invocation with null-guarded track is idempotent`() {
        var track: Any? = Any()
        var releaseCalls = 0
        val runOnce = {
            val current = track
            track = null
            LiveAudio.releaseTrackSequence(
                stopTrack = { if (current != null) runCatching { } },
                joinPlayThread = {},
                releaseTrack = { if (current != null) releaseCalls++ },
                clearDevice = {},
            )
        }
        runOnce()
        runOnce()
        assertThat(track).isNull()
        assertThat(releaseCalls).isEqualTo(1)
    }

    @Test
    fun `safePlayedFrames clamps out-of-range head positions and handles exceptions`() {
        assertThat(LiveAudio.safePlayedFrames({ throw IllegalStateException("closed") }, 0L, 500L)).isEqualTo(0L)
        assertThat(LiveAudio.safePlayedFrames({ 50 }, headOffset = 100L, enqueued = 500L)).isEqualTo(0L)
        assertThat(LiveAudio.safePlayedFrames({ 900 }, headOffset = 100L, enqueued = 500L)).isEqualTo(500L)
        assertThat(LiveAudio.safePlayedFrames({ 350 }, headOffset = 100L, enqueued = 500L)).isEqualTo(250L)
    }
}
