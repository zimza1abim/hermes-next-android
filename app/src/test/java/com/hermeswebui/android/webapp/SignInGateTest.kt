package com.hermeswebui.android.webapp

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.concurrent.Executor

class SignInGateTest {
    @Test
    fun `a ticket goes before the pages that wait, and nothing is lost or done twice`() {
        val turns = ArrayDeque<Runnable>()
        val line = OneByOne(Executor { turns += it })
        val done = mutableListOf<String>()
        fun page(name: String) = line.add(first = false) { done += name }
        fun ticket(name: String) = line.add(first = true) { done += name }

        page("page 1")
        page("page 2")
        turns.removeFirst().run()
        // The first page is through; the connection drops while the others wait.
        page("page 3")
        ticket("ticket of the chat")
        ticket("ticket of the monitor")
        while (turns.isNotEmpty()) turns.removeFirst().run()

        assertThat(done).containsExactly("page 1", "ticket of the chat", "ticket of the monitor", "page 2", "page 3").inOrder()
    }
}
