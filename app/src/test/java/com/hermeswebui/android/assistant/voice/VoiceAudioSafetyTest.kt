package com.hermeswebui.android.assistant.voice

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VoiceAudioSafetyTest {
    @Test
    fun `safePlayedFrames returns zero when AudioTrack throws IllegalStateException`() {
        assertThat(LiveAudio.safePlayedFrames({ throw IllegalStateException("released") }, 0L, 1000L))
            .isEqualTo(0L)
        assertThat(LiveAudio.safePlayedFrames({ 500 }, 100L, 1000L))
            .isEqualTo(400L)
        assertThat(LiveAudio.safePlayedFrames({ 2000 }, 100L, 1000L))
            .isEqualTo(1000L)
    }

    @Test
    fun `releaseTrackSequence stops track before joining playThread then releases and clears device`() {
        val events = mutableListOf<String>()
        LiveAudio.releaseTrackSequence(
            stopTrack = { events += "stop" },
            joinPlayThread = { events += "join" },
            releaseTrack = { events += "release" },
            clearDevice = { events += "clearDevice" },
        )
        assertThat(events).containsExactly("stop", "join", "release", "clearDevice").inOrder()
    }

    @Test
    fun `voice service startForegroundSafely catches IllegalStateException and SecurityException`() {
        assertThat(VoiceService.startForegroundSafely { }).isTrue()
        assertThat(VoiceService.startForegroundSafely {
            throw IllegalStateException("background start refused")
        }).isFalse()
        assertThat(VoiceService.startForegroundSafely {
            throw SecurityException("microphone permission revoked")
        }).isFalse()
    }

    @Test
    fun `isCurrentSocket rejects stale generation, cleaned up controller, or replaced socket`() {
        val oldSocket = Any()
        val newSocket = Any()
        assertThat(LiveController.isCurrentSocket(false, 2L, 2L, newSocket, newSocket)).isTrue()
        assertThat(LiveController.isCurrentSocket(false, 2L, 2L, newSocket, oldSocket)).isFalse()
        assertThat(LiveController.isCurrentSocket(false, 1L, 2L, newSocket, newSocket)).isFalse()
        assertThat(LiveController.isCurrentSocket(true, 2L, 2L, newSocket, newSocket)).isFalse()
    }

    @Test
    fun `new Connect after HangUp clears previous resume handle`() {
        val settings = VoiceSettings()
        var state = LiveMachine.reduce(VoiceState(), VoiceInput.Connect(settings, "Nova"), 0L).state
        state = LiveMachine.reduce(state, VoiceInput.Server(LiveEvent.ResumeHandle("old-handle", resumable = true)), 10L).state
        assertThat(state.handle).isEqualTo("old-handle")

        val ended = LiveMachine.reduce(state, VoiceInput.HangUp, 20L).state
        assertThat(ended.handle).isNull()

        val restarted = LiveMachine.reduce(ended, VoiceInput.Connect(settings, "Atlas"), 30L)
        assertThat(restarted.state.handle).isNull()
        assertThat(restarted.effects).contains(VoiceEffect.OpenSocket(null))
    }
}
