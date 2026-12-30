package com.hermeswebui.android.assistant.voice

import com.hermeswebui.android.assistant.voice.*
import com.hermeswebui.android.assistant.*
import org.junit.Test
import org.junit.Assert.*
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking

class AuditRegressionTest {
    private fun listening() = VoiceState(phase = VoicePhase.Listening)

    @Test fun mountedServerProbeMustKeepConfiguredPrefix() {
        val path = AtomicReference<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            path.set(exchange.requestURI.path)
            val code = if (exchange.requestURI.path == "/mount/api/status") 200 else 404
            exchange.sendResponseHeaders(code, -1)
            exchange.close()
        }
        server.start()
        try {
            val reachable = runBlocking { com.hermeswebui.android.data.HermesApiClient.isServerReachable("http://127.0.0.1:${server.address.port}/mount", 1_000) }
            println("mounted server: requested=${path.get()}; reachable=$reachable")
            assertEquals("/mount/api/status", path.get())
        } finally { server.stop(0) }
    }

    @Test fun aQuestionThatMayNotHaveArrivedMustNotHoldTheScreen() {
        // The owner's rule: every chat is reachable whatever is in flight. A question the socket had may
        // already be at the server, so its chat keeps the record and nothing is handed to the field.
        val state = AssistantState(turns = listOf(AssistantTurn("pending", AssistantMode.ASK, "question", "question", status = TurnStatus.SENDING)))
        val (next, _) = AssistantMachine.reduce(state, AssistantInput.OpenChat("stored-2", null, leave = true))
        println("sending before receipt: opened=${next.storedId}; unsent=${state.unsentQuestions}")
        assertEquals("stored-2", next.storedId)
        assertTrue(state.unsentQuestions.isEmpty())
    }


    @Test fun overlappingToolCallMustNotReplaceOutstandingCall() {
        val first = LiveMachine.reduce(listening(), VoiceInput.Server(LiveEvent.ToolCall(listOf(ToolInvocation("A", "ask_hermes", "first")))), 1)
        val second = LiveMachine.reduce(first.state, VoiceInput.Server(LiveEvent.ToolCall(listOf(ToolInvocation("B", "ask_hermes", "second")))), 2)
        println("overlap: pending=${second.state.pendingCall?.id}; effects=${second.effects.map { it.javaClass.simpleName }}")
        assertEquals("A", second.state.pendingCall?.id)
    }

    @Test fun mutedReconnectMustNotStartMicrophone() {
        val initial = listening().copy(muted = true)
        val result = LiveMachine.reduce(initial, VoiceInput.Server(LiveEvent.SetupComplete), 1)
        println("muted setup: muted=${result.state.muted}; effects=${result.effects}")
        assertFalse(result.effects.contains(VoiceEffect.StartMicrophone))
    }

    @Test fun connectingMustExpireWithoutSetupReply() {
        val start = LiveMachine.reduce(VoiceState(), VoiceInput.Connect(VoiceSettings()), 0)
        val afterDay = LiveMachine.reduce(start.state, VoiceInput.Tick, 86_400_000)
        println("setup timeout: phase after 24h=${afterDay.state.phase}")
        assertTrue(afterDay.state.phase is VoicePhase.Ended || afterDay.state.phase is VoicePhase.Reconnecting)
    }

    @Test fun turnCompleteMustNotClaimListeningWhileAudioRemains() {
        val audio = LiveMachine.reduce(listening(), VoiceInput.Server(LiveEvent.Audio(byteArrayOf(0, 0))), 1)
        val done = LiveMachine.reduce(audio.state, VoiceInput.Server(LiveEvent.TurnComplete), 2)
        println("turnComplete: phase=${done.state.phase}; queued=${done.state.queuedChunks}")
        assertTrue(done.state.phase is VoicePhase.ModelSpeaking)
    }

    @Test fun unknownFunctionMustNotAskHermes() {
        val result = LiveMachine.reduce(listening(), VoiceInput.Server(LiveEvent.ToolCall(listOf(ToolInvocation("X", "unknown", "do something")))), 1)
        println("unknown tool: effects=${result.effects.map { it.javaClass.simpleName }}")
        assertFalse(result.effects.any { it is VoiceEffect.AskHermes })
    }

    @Test fun voiceEchoMustNotEvictActiveTurn() {
        var state = AssistantState(link = AssistantLink.Ready, runtimeId = "session", storedId = "stored", shown = true,
            turns = listOf(AssistantTurn("active", AssistantMode.ASK, "question", "question", status = TurnStatus.STREAMING)))
        repeat(50) { i -> state = AssistantMachine.reduce(state, AssistantInput.VoiceEcho("echo-$i", true, "line")).first }
        println("voice echo: turns=${state.turns.size}; active=${state.activeTurn?.id}")
        assertNotNull(state.activeTurn)
    }
}
