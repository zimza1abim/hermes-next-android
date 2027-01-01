package com.hermeswebui.android.webapp

import com.hermeswebui.android.assistant.RoutineProtocol
import org.json.JSONObject

/**
 * What the routines bring while the app is away. Their runs are not among the live chats the monitor attaches to, so
 * nothing about them comes by itself: the server only says in which bot's chats something moved, and that bot's inbox
 * is read from where it was last told. Nothing is asked while nothing moves. Main thread only.
 */
internal class RoutineWatch(
    /** One gateway call on the monitor's socket; [reply] gets null when it was refused. */
    private val send: (method: String, params: JSONObject, reply: (JSONObject?) -> Unit) -> Unit,
    private val later: (delayMs: Long, run: () -> Unit) -> Unit,
    /** The bots of the server, by profile name. */
    private val bots: () -> List<String>,
    /** Whether the user asked that routine [job] of [profile] ends without a sound. */
    private val quiet: (job: String, profile: String) -> Boolean,
    /** How long to gather what moves before it is looked at: while an answer is written something always does. */
    private val gather: () -> Long,
    private val deliver: (GatewayEvent.RoutineEnded) -> Unit,
) {
    /** The time of the newest result that is no news any more, by bot. */
    private val marks = mutableMapOf<String, Double>()
    private val due = linkedSetOf<String>()
    private var waiting = false
    private var connection = 0
    /** The bots that gave no inbox on this connection, as with an older server: they are not asked with every chat that moves. */
    private val without = mutableSetOf<String>()

    /** The socket is ready: what came since the last one is found by comparing. */
    fun connected() {
        connection++
        waiting = false
        without.clear()
        due.clear()
        bots().forEach(::read)
    }

    /** Something moved in the chats of [profiles]; null when the server does not say whose. */
    fun changed(profiles: Set<String>?) {
        due += bots().filter { it !in without && (profiles == null || it in profiles) }
        if (waiting || due.isEmpty()) return
        waiting = true
        val mine = connection
        later(gather()) {
            if (mine != connection) return@later
            waiting = false
            due.toList().also { due.clear() }.forEach(::read)
        }
    }

    /** The app is on screen, where the user sees for themselves: what is there by the next time is no news. */
    fun clear() {
        connection++
        waiting = false
        due.clear()
        marks.clear()
    }

    fun saved(): Map<String, Double> = marks.toMap()

    /** What [saved] gave in an earlier process. */
    fun restore(told: Map<String, Double>) {
        marks.putAll(told)
    }

    private fun read(profile: String) {
        val mine = connection
        send("inbox.list", JSONObject().put("profile", profile).put("limit", PAGE)) { reply ->
            if (mine != connection) return@send
            val results = RoutineProtocol.results(reply, profile)
            if (results == null) {
                without += profile
                return@send
            }
            val from = marks[profile]
            val done = results.filterNot { it.running }
            marks[profile] = maxOf(from ?: 0.0, done.maxOfOrNull { it.at } ?: 0.0)
            // The first look only learns where to begin.
            if (from == null) return@send
            done.filter { it.at > from && it.unread && !quiet(it.job, profile) }.sortedBy { it.at }.takeLast(MOST)
                .forEach { deliver(GatewayEvent.RoutineEnded(it.chat, it.name, profile, it.preview.ifBlank { null })) }
        }
    }

    private companion object {
        const val PAGE = 20
        /** Of what came at once only the last is told. */
        const val MOST = 3
    }
}
