package com.hermeswebui.android.assistant.voice

/**
 * A finished call as it is kept in its chat: one message with what was said, which Hermes answers with a
 * summary. The chat shows it as a call that can be opened ([parse]) and the summary under it.
 */
data class CallRecord(val clock: String, val lines: List<VoiceLine>) {

    companion object {
        /** A long call keeps its end; at about 60 characters a line this is some 400 lines. */
        const val MAX_CHARS = 24_000

        /** What was only talk gets a sentence, and nothing asked for in the call is done a second time. */
        const val ASK: String =
            "위는 방금 끝난 음성 통화를 받아 적은 거야. 새로 실행하거나 찾아보지 말고, 통화에 나온 내용만으로 짧게 정리해 줘.\n" +
                "**핵심**, **지시한 것**, **남은 일** 순서로 제목을 달고 항목마다 한 줄씩 적어. 지시한 것에는 끝났는지 아직인지도 적어. " +
                "해당 없는 제목은 빼고, 잡담뿐이면 제목 없이 한 문장으로만 적어."

        private const val ME = "나"
        private const val MARK = "\n\n[음성 통화 "
        private val TAIL = Regex("^(\\d{2,}:\\d{2})(?: · ([^\\n]+?))?] ")

        /**
         * The message a call leaves; empty when the person said nothing, since there is nothing to keep.
         *
         * A new chat ([titled] false) is titled from its own first line, so it starts with the person's words:
         * neither a "음성 통화 02:11" label nor the bot's "여보세요" says what the call was about.
         */
        fun text(clock: String, bot: String?, lines: List<VoiceLine>, titled: Boolean): String {
            val name = bot?.takeIf { it.isNotBlank() }
            val said = lines.map { it.copy(text = it.text.replace(Regex("\\s+"), " ").trim()) }.filter { it.text.isNotEmpty() }
            val first = said.indexOfFirst { it.speaker == Speaker.ME }
            if (first < 0) return ""
            var used = 0
            val kept = said.drop(if (titled) 0 else first).takeLastWhile { line -> (used == 0 || used + line.text.length <= MAX_CHARS).also { used += line.text.length } }
            return kept.joinToString("\n") { (if (it.speaker == Speaker.ME) ME else name ?: "Hermes") + ": " + it.text } +
                MARK + clock + (name?.let { " · $it" }.orEmpty()) + "] " + ASK
        }

        /** The call a message holds, or null when it is any other message. Reads the records of older versions too. */
        fun parse(text: String): CallRecord? {
            val at = text.lastIndexOf(MARK)
            if (at <= 0) return null
            val tail = TAIL.find(text.substring(at + MARK.length)) ?: return null
            val bot = tail.groupValues[2].ifEmpty { "Hermes" }
            val lines = mutableListOf<VoiceLine>()
            text.substring(0, at).lines().forEach { line ->
                when {
                    line.startsWith("$ME: ") -> lines += VoiceLine(Speaker.ME, line.removePrefix("$ME: "))
                    line.startsWith("$bot: ") -> lines += VoiceLine(Speaker.BOT, line.removePrefix("$bot: "))
                    line.isNotBlank() && lines.isNotEmpty() -> lines[lines.lastIndex] = lines.last().let { it.copy(text = it.text + "\n" + line) }
                }
            }
            return CallRecord(tail.groupValues[1], lines).takeIf { lines.isNotEmpty() }
        }
    }
}
