package com.hermeswebui.android.assistant.voice

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LiveControllerTest {

    @Test
    fun `isCurrentSocket guards against stale generation, cleaned up controller, and swapped socket`() {
        val current = Any()
        val stale = Any()

        assertThat(LiveController.isCurrentSocket(cleanedUp = false, callbackGen = 5L, currentGen = 5L, currentSocket = current, callbackSocket = current)).isTrue()
        assertThat(LiveController.isCurrentSocket(cleanedUp = false, callbackGen = 4L, currentGen = 5L, currentSocket = current, callbackSocket = current)).isFalse()
        assertThat(LiveController.isCurrentSocket(cleanedUp = true, callbackGen = 5L, currentGen = 5L, currentSocket = current, callbackSocket = current)).isFalse()
        assertThat(LiveController.isCurrentSocket(cleanedUp = false, callbackGen = 5L, currentGen = 5L, currentSocket = current, callbackSocket = stale)).isFalse()
    }

    @Test
    fun `HangUp transitions to Ended and emits stop-mic, stop-playback, close-socket cleanup effects`() {
        val settings = VoiceSettings()
        var state = LiveMachine.reduce(VoiceState(), VoiceInput.Connect(settings, "Nova"), 0L).state
        state = LiveMachine.reduce(state, VoiceInput.SocketOpened, 5L).state
        state = LiveMachine.reduce(state, VoiceInput.Server(LiveEvent.SetupComplete), 10L).state

        val ended = LiveMachine.reduce(state, VoiceInput.HangUp, 20L)
        assertThat(ended.state.phase).isInstanceOf(VoicePhase.Ended::class.java)
        assertThat(ended.state.endReason).isEqualTo(VoiceEndReason.USER)
        assertThat(ended.state.handle).isNull()
        val cleanup = ended.effects.filterIsInstance<VoiceEffect.Cleanup>().single()
        assertThat(cleanup.reason).isEqualTo(VoiceEndReason.USER)
        assertThat(cleanup.resources).isNotEmpty()
    }

    @Test
    fun `Retry from Ended state resets phase, endReason, and opens a fresh socket`() {
        val settings = VoiceSettings()
        var state = LiveMachine.reduce(VoiceState(), VoiceInput.Connect(settings, "Nova"), 0L).state
        state = LiveMachine.reduce(state, VoiceInput.Fatal(VoiceEndReason.ERROR, "네트워크 오류"), 10L).state
        assertThat(state.phase).isInstanceOf(VoicePhase.Ended::class.java)

        val retried = LiveMachine.reduce(state, VoiceInput.Retry, 20L)
        assertThat(retried.state.phase).isEqualTo(VoicePhase.Connecting)
        assertThat(retried.state.endReason).isNull()
        assertThat(retried.effects).contains(VoiceEffect.OpenSocket(null))
    }
}
