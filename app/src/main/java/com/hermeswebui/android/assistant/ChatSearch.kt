package com.hermeswebui.android.assistant

import com.hermeswebui.android.webapp.HttpAnswer
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/**
 * The chats the server has for [needle], by what was said in them or what they are called, newest first. [asking]: not
 * every bot's chats were looked through yet. [failed]: some could not be.
 */
internal data class ChatsFound(val needle: String = "", val rows: List<ChatRow> = emptyList(), val asking: Boolean = false, val failed: Boolean = false)

/**
 * Looks for words in all chats, also those too old for the list. Each bot keeps its own chats, so each is asked, one
 * after the other: the calls share a queue with everything else the app reads. Main thread only.
 */
internal class ChatSearch(private val http: (String, String, JSONObject?, (HttpAnswer) -> Unit) -> Unit) {
    val found = MutableStateFlow(ChatsFound())
    private var round = 0

    /** Looks for [needle] in the chats of [bots]; without any name the server looks in its own bot's. */
    fun find(needle: String, bots: List<String>) {
        val mine = ++round
        if (needle.length < LEAST) {
            found.value = ChatsFound()
            return
        }
        // The same words once more, for another bot or after a failure: what is known stays in sight meanwhile.
        found.value = ChatsFound(needle, found.value.rows.takeIf { found.value.needle == needle }.orEmpty(), asking = true)
        next(mine, needle, bots.ifEmpty { listOf(null) })
    }

    private fun next(mine: Int, needle: String, bots: List<String?>) {
        http("GET", AssistantProtocol.searchPath(needle, bots.first()), null) { answer ->
            // Something else is looked for by now.
            if (mine != round) return@http
            val rows = answer.body.takeIf { answer.ok }?.let(AssistantProtocol::found)
            val left = bots.drop(1)
            found.value = found.value.let { so ->
                so.copy(
                    rows = (so.rows + rows.orEmpty()).distinctBy { it.profile to it.id }.sortedByDescending { it.lastActiveAt ?: 0.0 },
                    asking = left.isNotEmpty(),
                    // A server that has no such search has nothing to try again.
                    failed = so.failed || (rows == null && answer.code != 404),
                )
            }
            if (left.isNotEmpty()) next(mine, needle, left)
        }
    }

    companion object {
        /** One letter is in every chat. */
        const val LEAST = 2
    }
}
