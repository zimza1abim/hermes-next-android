package com.hermeswebui.android.webapp

import org.json.JSONObject

/**
 * Finds answers that came and went between two looks at a bot's live chats. What moves in the chats of the other bots
 * is not announced, so a short answer is over before its chat is followed; what tells of it is that the chat has more
 * messages than before, or is newer than any seen before. Pure; kept by the monitor's connection.
 */
internal class QuickTurns {
    private class Seen(val counts: MutableMap<String, Int> = mutableMapOf(), var newest: Double = 0.0)

    private val seen = mutableMapOf<String, Seen>()

    /** The chats of [bot] in which an answer ended since the last look, from the answer to `session.active_list`. The first look only learns what is there. */
    fun look(bot: String, answer: JSONObject): List<String> {
        val rows = answer.optJSONArray("sessions")?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it) } } ?: return emptyList()
        val before = seen[bot]
        val now = before ?: Seen().also { seen[bot] = it }
        val floor = now.newest
        val ended = mutableListOf<String>()
        rows.forEach { row ->
            val id = row.optString("id").ifEmpty { return@forEach }
            val count = (row.opt("message_count") as? Number)?.toInt() ?: return@forEach
            val started = (row.opt("started_at") as? Number)?.toDouble() ?: 0.0
            now.newest = maxOf(now.newest, started)
            // One at work is followed by now, and its end will be heard.
            if (row.optString("status") != "idle") {
                now.counts[id] = Int.MAX_VALUE
                return@forEach
            }
            val had = now.counts.put(id, count)
            // An old chat that somebody opened elsewhere turns up here too, with nothing new in it.
            val news = if (had == null) started > floor && count > 1 else had != Int.MAX_VALUE && count > had
            if (before != null && news) ended += id
        }
        return ended
    }

    fun clear() = seen.clear()

    companion object {
        /** The last words of the bot in [resumed], the answer to `session.resume`; null when the last word there is not its own. */
        fun lastAnswer(resumed: JSONObject): String? {
            val rows = resumed.optJSONArray("messages") ?: return null
            val last = (rows.length() - 1 downTo 0).firstNotNullOfOrNull { rows.optJSONObject(it)?.takeIf { row -> row.opt("role") == "assistant" || row.opt("role") == "user" } } ?: return null
            if (last.opt("role") != "assistant") return null
            return ((last.opt("text") ?: last.opt("content")) as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }
    }
}
