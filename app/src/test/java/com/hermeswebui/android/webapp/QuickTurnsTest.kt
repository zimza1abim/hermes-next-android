package com.hermeswebui.android.webapp

import com.google.common.truth.Truth.assertThat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class QuickTurnsTest {
    private val quick = QuickTurns()
    private fun row(id: String, count: Int, started: Double, status: String = "idle") = JSONObject().put("id", id).put("message_count", count).put("started_at", started).put("status", status)
    private fun look(vararg rows: JSONObject, bot: String = "nova") = quick.look(bot, JSONObject().put("sessions", JSONArray(rows.toList())))

    @Test
    fun `an answer between two looks is found once`() {
        assertThat(look(row("a", 4, 10.0))).isEmpty()
        assertThat(look(row("a", 6, 10.0), row("new", 2, 20.0))).containsExactly("a", "new")
        assertThat(look(row("a", 6, 10.0), row("new", 2, 20.0))).isEmpty()
        // Each bot has a first look of its own.
        assertThat(look(row("b", 9, 90.0), bot = "mir")).isEmpty()
    }

    @Test
    fun `a chat that is followed, one only opened again and one without an answer are not`() {
        look(row("a", 4, 10.0))
        assertThat(look(row("a", 5, 10.0, "working"), row("old", 30, 3.0), row("empty", 1, 21.0))).isEmpty()
        // Its end was heard by whoever followed it.
        assertThat(look(row("a", 8, 10.0))).isEmpty()
        assertThat(look(row("a", 10, 10.0))).containsExactly("a")
    }

    @Test
    fun `what was heard or read by now is no news at the next look, also in a chat never seen before`() {
        look(row("a", 4, 10.0))
        quick.heard("a")
        quick.heard("new")
        assertThat(look(row("a", 6, 10.0), row("new", 2, 20.0))).isEmpty()
        // Only until then: what comes after it is told again.
        assertThat(look(row("a", 8, 10.0), row("new", 4, 20.0))).containsExactly("a", "new")
    }

    @Test
    fun `a chat ends with the bot's last words, with a failure, or with a question nobody answered`() {
        fun rows(key: String, words: String, vararg rows: Pair<String, String>) = JSONObject().put(key, JSONArray(rows.map { (role, text) -> JSONObject().put("role", role).put(words, text) }))
        val answered = QuickTurns.End(TurnOutcome.COMPLETE, "나.")
        assertThat(QuickTurns.end(rows("messages", "content", "user" to "가?", "assistant" to "나.", "tool" to "x"))).isEqualTo(answered)
        val page = rows("rows", "text", "user" to "가?", "assistant" to " 나. ")
        assertThat(QuickTurns.end(page)).isEqualTo(answered)
        page.getJSONArray("rows").getJSONObject(1).put("display_kind", "failed_turn")
        assertThat(QuickTurns.end(page)).isEqualTo(QuickTurns.End(TurnOutcome.ERROR, "나."))
        assertThat(QuickTurns.end(rows("rows", "text", "assistant" to "나.", "user" to "또?"))).isEqualTo(QuickTurns.End(TurnOutcome.INTERRUPTED, null))
        assertThat(QuickTurns.end(rows("rows", "text", "user" to "가?", "assistant" to ""))).isEqualTo(QuickTurns.End(TurnOutcome.COMPLETE, null))
        assertThat(QuickTurns.end(JSONObject())).isNull()
    }
}
