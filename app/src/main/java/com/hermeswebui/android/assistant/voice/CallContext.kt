package com.hermeswebui.android.assistant.voice

import com.hermeswebui.android.assistant.AssistantMedia
import com.hermeswebui.android.assistant.AssistantState
import com.hermeswebui.android.assistant.HistoryRole
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What a call knows before it starts, and how the bot picks it up.
 *
 * The live model is a fresh session. A call from a chat that already has something in it is given that chat,
 * as the turns they were, so "그거 지워 줘" means something. A call from a new chat is given nothing. Titles
 * and other bots' chats are left out: a call told only that it had a past made one up.
 */
object CallContext {

    /** Enough for a dozen exchanges; what is older is Hermes's to recall (`ask_hermes`). */
    const val MAX_CHARS = 4_000

    /** One message; a long answer is cut, not dropped. */
    const val LINE_CHARS = 400

    /** More rows than ever fit are not looked at: a chat can have hundreds, and a call is connecting. */
    private const val ROWS = 60

    /** [lastAt] is when the last of [lines] was said, in epoch milliseconds, if the server or this phone knew. */
    data class Memory(val lines: List<VoiceLine> = emptyList(), val lastAt: Long? = null)

    /** The chat on screen: what the server had of it, then this screen's own turns. */
    fun of(chat: AssistantState): Memory {
        val lines = mutableListOf<VoiceLine>()
        // An earlier call is told as it was spoken, so its summary, the answer to it, says nothing new.
        var told = false
        fun me(text: String) {
            val call = CallRecord.parse(text)
            told = call != null
            // A picture is a line with its place on the server, which is nobody's business but the server's.
            if (call != null) lines += call.lines else lines += VoiceLine(Speaker.ME, AssistantMedia.extract(text).text)
        }
        fun bot(text: String) {
            val said = if (told) "" else AssistantMedia.extract(text).text.take(LINE_CHARS * 5)
            if (said.isNotBlank()) HermesHandOff.polish(said).takeIf { it != HermesHandOff.EMPTY_SPEECH }?.let { lines += VoiceLine(Speaker.BOT, it) }
            told = false
        }
        chat.history.filter { it.role != HistoryRole.NOTICE }.takeLast(ROWS).forEach { if (it.role == HistoryRole.USER) me(it.text) else bot(it.text) }
        chat.turns.forEach { turn ->
            if (turn.question.isNotBlank()) me(turn.question)
            if (turn.status.finished) bot(turn.answer)
        }
        val kept = newest(lines)
        val lastAt = chat.turns.lastOrNull()?.let { it.answeredAt ?: it.askedAt } ?: chat.history.lastOrNull()?.at
        return Memory(kept, lastAt.takeIf { kept.isNotEmpty() })
    }

    /** The newest of [lines] that fit, in the order they were said. One speaker's lines in a row become one. */
    fun newest(lines: List<VoiceLine>): List<VoiceLine> {
        val joined = mutableListOf<VoiceLine>()
        lines.forEach { line ->
            val text = line.text.replace(Regex("\\s+"), " ").trim().take(LINE_CHARS)
            val last = joined.lastOrNull()
            when {
                text.isEmpty() -> Unit
                last?.speaker != line.speaker -> joined += VoiceLine(line.speaker, text)
                // The same words twice in a row are one message that arrived twice.
                last.text != text -> joined[joined.lastIndex] = last.copy(text = last.text + "\n" + text)
            }
        }
        var used = 0
        return joined.takeLastWhile { line -> (used == 0 || used + line.text.length <= MAX_CHARS).also { used += line.text.length } }
    }

    /**
     * What the bot is told when the call connects. It answers a phone; it does not make conversation. Told the
     * time of day and to greet, it asked about dinner in nearly every call, whatever the chat had been about.
     */
    fun opening(memory: Memory, now: Long): String {
        if (memory.lines.isEmpty()) {
            return "(전화가 연결됐다. 상대가 너에게 건 전화고, 너는 받는 쪽이다. 네 말투로 전화 받는 짧은 한마디만 하고, " +
                "상대가 용건을 말할 때까지 기다린다. 다른 말이나 질문을 덧붙이지 않는다.)"
        }
        val last = memory.lastAt?.let { " 마지막 대화는 ${since(it, now)}이다." }.orEmpty()
        return "(전화가 연결됐다. 상대가 너에게 건 전화고, 너는 받는 쪽이다. 위 채팅을 이어서 건 전화다.$last 네 말투로 짧게 전화를 받는다. " +
            "그 채팅에 아직 끝나지 않은 용건이 있으면 그 용건 때문인지 짧게 덧붙이고, 이미 끝난 이야기면 전화만 받는다. " +
            "아직 부탁받은 일은 없으니 아무것도 실행하거나 확인하지 않는다. 새로운 화제는 꺼내지 않고, 이름을 모르면 부르지 않는다.)"
    }

    /** [lines] in words, for the instructions of a model that does not take them as turns. */
    fun told(lines: List<VoiceLine>): String = if (lines.isEmpty()) "" else lines.joinToString(
        "\n", prefix = "이 전화 직전까지 이 사람과 나눈 채팅이에요. 이어지는 이야기로 알고 있어요.\n",
    ) { (if (it.speaker == Speaker.ME) "상대: " else "너: ") + it.text }

    internal fun since(at: Long, now: Long): String {
        val minutes = ((now - at) / 60_000).coerceAtLeast(0)
        return when {
            minutes < 60 -> "방금 전"
            minutes < 24 * 60 -> "${minutes / 60}시간 전"
            else -> "${minutes / (24 * 60)}일 전"
        }
    }

    /** The clock, as a fact to answer with and never as something to open with. */
    fun clock(now: Long): String =
        "지금은 ${SimpleDateFormat("yyyy년 M월 d일 EEEE HH:mm", Locale.KOREA).format(Date(now))}. 물어볼 때만 쓰고 먼저 꺼내지 않아요."
}
