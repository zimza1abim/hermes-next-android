package com.hermeswebui.android.assistant

import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** A chat whose bot stands still until somebody answers: whether it may do something, [approval], or a question it has. */
internal data class WaitingChat(val id: String, val title: String?, val profile: String, val approval: Boolean)

/**
 * Finds the chats that wait for an answer, whoever's they are and also those the list does not show. The server has no
 * list of them: each bot is asked for its live chats, and a waiting one for what it waits for. The same answers tell
 * that something went on in a chat on another device, which is passed on as [moved]. Main thread only.
 */
internal class WaitingChats(private val ask: (String, JSONObject, (AssistantFrame.Reply?) -> Unit) -> Unit, private val moved: () -> Unit = {}) {
    val chats = MutableStateFlow<List<WaitingChat>>(emptyList())
    private var round = 0
    private var busy = false
    private val live = mutableMapOf<String, Set<String>>()

    fun look(profiles: List<String>) {
        // One look at a time; the next one comes soon enough.
        if (busy || profiles.isEmpty()) return
        busy = true
        val mine = ++round
        val found = mutableMapOf<String, List<WaitingChat>>()
        var left = profiles.size
        var news = false
        fun part(profile: String, chats: List<WaitingChat>) {
            if (mine != round) return
            found[profile] = chats
            if (--left > 0) return
            busy = false
            this.chats.value = profiles.flatMap { found[it].orEmpty() }
            if (news) moved()
        }
        profiles.forEach { profile ->
            ask("session.active_list", JSONObject().put("profile", profile)) { reply ->
                val rows = reply?.takeIf { it.ok }?.result?.optJSONArray("sessions")
                // What could not be read stays as it was.
                if (rows == null) return@ask part(profile, chats.value.filter { it.profile == profile })
                if (mine == round) {
                    val now = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.map { "${it.optString("id")} ${it.opt("message_count")} ${it.optString("status")} ${it.optString("title")}" }.toSet()
                    val before = live.put(profile, now)
                    if (before != null && before != now) news = true
                }
                val waiting = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.filter { it.optString("status") == "waiting" && it.optString("id").isNotEmpty() }
                if (waiting.isEmpty()) return@ask part(profile, emptyList())
                details(profile, waiting) { part(profile, it) }
            }
        }
    }

    private fun details(profile: String, rows: List<JSONObject>, done: (List<WaitingChat>) -> Unit) {
        val found = arrayOfNulls<WaitingChat>(rows.size)
        var left = rows.size
        rows.forEachIndexed { index, row ->
            val id = row.getString("id")
            ask("approval.pending", JSONObject().put("session_id", id).put("profile", profile)) { reply ->
                val approval = (reply?.takeIf { it.ok }?.result?.optJSONArray("approvals")?.length() ?: 0) > 0
                found[index] = WaitingChat(id, row.optString("title").ifBlank { null }, profile, approval)
                if (--left == 0) done(found.filterNotNull())
            }
        }
    }

    /** Another server: nothing of the one before waits here. */
    fun clear() {
        round++
        busy = false
        live.clear()
        chats.value = emptyList()
    }
}
