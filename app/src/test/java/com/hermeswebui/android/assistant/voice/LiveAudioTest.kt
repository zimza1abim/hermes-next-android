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

    @Test
    fun `a headset wins over the loudspeaker, wired ones included`() {
        val speaker = android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        val earpiece = android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
        val wired = android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET
        val usb = android.media.AudioDeviceInfo.TYPE_USB_HEADSET
        val bluetooth = android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        org.junit.Assert.assertEquals(2, LiveAudio.preferredDevice(listOf(earpiece, speaker, wired), speaker = true))
        org.junit.Assert.assertEquals(1, LiveAudio.preferredDevice(listOf(speaker, usb), speaker = true))
        org.junit.Assert.assertEquals(2, LiveAudio.preferredDevice(listOf(speaker, wired, bluetooth), speaker = false))
        org.junit.Assert.assertEquals(1, LiveAudio.preferredDevice(listOf(earpiece, speaker), speaker = true))
        org.junit.Assert.assertEquals(0, LiveAudio.preferredDevice(listOf(earpiece, speaker), speaker = false))
        org.junit.Assert.assertNull(LiveAudio.preferredDevice(emptyList(), speaker = true))
    }

    /** What is heard now is looked up with every frame of a call; it must be the very window a look from the start finds. */
    @Test
    fun `the window being heard is the first that ends later`() {
        val ends = longArrayOf(480, 960, 1_440, 1_500, 1_980)
        (0L..2_000L step 20).forEach { played ->
            val plain = ends.indexOfFirst { it > played }.let { if (it < 0) ends.size else it }
            assertThat(LiveAudio.firstAfter(played, ends.size) { ends[it] }).isEqualTo(plain)
        }
        assertThat(LiveAudio.firstAfter(0, 0) { error("nothing to look at") }).isEqualTo(0)
        var looks = 0
        LiveAudio.firstAfter(3_000, 4_096) { looks++; it + 1L }
        assertThat(looks).isAtMost(13)
    }
}
