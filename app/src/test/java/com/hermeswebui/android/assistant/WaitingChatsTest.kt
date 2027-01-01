package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.Test

class WaitingChatsTest {
    private val calls = mutableListOf<Triple<String, JSONObject, (AssistantFrame.Reply?) -> Unit>>()
    private val waiting = WaitingChats { method, params, done -> calls += Triple(method, params, done) }
    private fun answer(result: String?) = calls.removeAt(0).third(result?.let { AssistantFrame.Reply(1, result = JSONObject(it)) })

    @Test
    fun `a chat that stands still is found with what it wants, whoever's it is`() {
        waiting.look(listOf("main", "nova"))
        answer("""{"sessions":[{"id":"a","title":"정리","status":"waiting"},{"id":"b","status":"working"},{"id":"c","title":"","status":"waiting"}]}""")
        answer("""{"sessions":[]}""")
        assertThat(calls.map { it.first + " " + it.second.getString("session_id") + " " + it.second.getString("profile") }).containsExactly("approval.pending a main", "approval.pending c main").inOrder()
        answer("""{"approvals":[{"request_id":"1","command":"rm x","description":"오래된 기록을 지워요"}]}""")
        // Not half of it.
        assertThat(waiting.chats.value).isEmpty()
        answer("""{"approvals":[]}""")
        assertThat(waiting.chats.value).containsExactly(WaitingChat("a", "정리", "main", true), WaitingChat("c", null, "main", false)).inOrder()
    }

    @Test
    fun `it is gone once it was answered, and stays while nothing is known`() {
        waiting.look(listOf("main"))
        // A second look does not run into the first.
        waiting.look(listOf("main"))
        assertThat(calls).hasSize(1)
        answer("""{"sessions":[{"id":"a","status":"waiting"}]}""")
        answer(null)
        assertThat(waiting.chats.value.single().id).isEqualTo("a")
        waiting.look(listOf("main"))
        answer(null)
        assertThat(waiting.chats.value).hasSize(1)
        waiting.look(listOf("main"))
        answer("""{"sessions":[{"id":"a","status":"working"}]}""")
        assertThat(waiting.chats.value).isEmpty()
    }

    @Test
    fun `an answer of the server before is not taken`() {
        waiting.look(listOf("main"))
        waiting.clear()
        answer("""{"sessions":[{"id":"a","status":"waiting"}]}""")
        answer("""{"approvals":[]}""")
        assertThat(waiting.chats.value).isEmpty()
        waiting.look(listOf("main"))
        assertThat(calls).hasSize(1)
    }
}
