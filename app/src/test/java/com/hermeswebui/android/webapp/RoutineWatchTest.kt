package com.hermeswebui.android.webapp

import com.google.common.truth.Truth.assertThat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class RoutineWatchTest {
    private val calls = mutableListOf<Pair<String, (JSONObject?) -> Unit>>()
    private val timers = mutableListOf<() -> Unit>()
    private val told = mutableListOf<GatewayEvent.RoutineEnded>()
    private var quiet = setOf<String>()
    private val watch = watch()

    private fun watch() = RoutineWatch({ method, params, reply -> check(method == "inbox.list"); calls += params.getString("profile") to reply }, { _, run -> timers += run }, { listOf("main", "nova") }, { job, profile -> "$profile/$job" in quiet }, { 4_000 }, { told += it })

    private fun item(chat: String, at: Double, job: String = "j", unread: Boolean = true, running: Boolean = false) =
        JSONObject().put("session_id", chat).put("job_id", job).put("job_name", "아침").put("delivered_at", at).put("preview", "맑아요").put("unread", unread).put("running", running)
    private fun inbox(vararg items: JSONObject) = JSONObject().put("items", JSONArray(items.toList()))
    private fun answer(vararg items: JSONObject) = calls.removeAt(0).second(inbox(*items))
    private fun tick() = timers.toList().also { timers.clear() }.forEach { it() }

    @Test
    fun `only what came after the first look is told, and once`() {
        watch.connected()
        answer(item("old", 1.0))
        answer()
        assertThat(told).isEmpty()
        watch.changed(setOf("nova"))
        watch.changed(setOf("nova", "stranger"))
        tick()
        assertThat(calls.map { it.first }).containsExactly("nova")
        answer(item("b", 5.0), item("running", 6.0, running = true))
        assertThat(told).containsExactly(GatewayEvent.RoutineEnded("b", "아침", "nova", "맑아요"))
        watch.changed(null)
        tick()
        answer(item("old", 1.0))
        answer(item("b", 5.0), item("running", 7.0))
        assertThat(told.map { it.sessionId }).containsExactly("b", "running").inOrder()
    }

    @Test
    fun `a quiet routine and one that was read already say nothing, and not later either`() {
        watch.connected()
        answer()
        answer()
        quiet = setOf("nova/j")
        watch.changed(setOf("nova"))
        tick()
        answer(item("a", 3.0), item("read", 4.0, job = "k", unread = false), item("loud", 2.0, job = "k"))
        assertThat(told.map { it.sessionId }).containsExactly("loud")
        quiet = emptySet()
        watch.changed(setOf("nova"))
        tick()
        answer(item("a", 3.0))
        assertThat(told).hasSize(1)
    }

    @Test
    fun `what came while the phone was away from the server is told when it is back, what was on screen is not`() {
        watch.restore(mapOf("nova" to 2.0))
        watch.connected()
        answer(item("main", 9.0))
        answer(item("missed", 3.0))
        assertThat(told.map { it.sessionId }).containsExactly("missed")
        assertThat(watch.saved()).containsExactly("main", 9.0, "nova", 3.0)
        watch.clear()
        watch.connected()
        answer(item("seen", 20.0))
        answer(item("seen too", 21.0))
        assertThat(told).hasSize(1)
    }

    @Test
    fun `an answer of an earlier connection counts for nothing and a server without an inbox is left alone`() {
        watch.connected()
        val late = calls.toList()
        calls.clear()
        watch.connected()
        late.forEach { it.second(inbox(item("x", 1.0))) }
        assertThat(watch.saved()).isEmpty()
        calls.removeAt(0).second(null)
        calls.removeAt(0).second(null)
        watch.changed(null)
        assertThat(timers).isEmpty()
    }

    @Test
    fun `whose chats moved is read from the notice`() {
        assertThat(GatewayMonitorLink.changedBots(JSONObject("""{"profiles":["nova"],"changes":[]}"""))).containsExactly("nova")
        assertThat(GatewayMonitorLink.changedBots(JSONObject("{}"))).isNull()
    }
}
