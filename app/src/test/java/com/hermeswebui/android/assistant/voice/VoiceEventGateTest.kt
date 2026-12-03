package com.hermeswebui.android.assistant.voice

import org.junit.Assert.*
import org.junit.Test

class VoiceEventGateTest {
    @Test fun closeAndReplacementDiscardQueuedCallbacks() {
        val queue = ArrayDeque<() -> Unit>()
        val gate = VoiceEventGate { queue.addLast(it) }
        var old = 0
        var current = 0
        val first = gate.token()
        gate.deliver(first) { old++ }
        gate.invalidate()
        gate.deliver(first) { old++ }
        gate.deliver(gate.token()) { current++ }
        while (queue.isNotEmpty()) queue.removeFirst().invoke()
        assertEquals(0, old)
        assertEquals(1, current)
    }
    @Test fun deliveryIsDeferredAndOrdered() {
        val queue = ArrayDeque<() -> Unit>()
        val gate = VoiceEventGate { queue.addLast(it) }
        val received = mutableListOf<Int>()
        gate.deliver(gate.token()) { received += 1 }
        gate.deliver(gate.token()) { received += 2 }
        assertTrue(received.isEmpty())
        while (queue.isNotEmpty()) queue.removeFirst().invoke()
        assertEquals(listOf(1, 2), received)
    }
}
