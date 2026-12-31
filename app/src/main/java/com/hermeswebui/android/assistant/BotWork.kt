package com.hermeswebui.android.assistant

import androidx.annotation.StringRes
import com.hermeswebui.android.R

/** One thing a bot did, or is doing, for an answer beside writing it. */
sealed interface WorkStep

/** A tool in use, or used. [detail] is the server's short word on it: a command, a file, what is searched for. */
data class ToolUse(val id: String, val name: String, val detail: String? = null, val running: Boolean = true, /** Seconds. */ val took: Double? = null) : WorkStep

/** What the model thought in one go, as far as it says; [open] while it goes on. [from] is where it began in the chat's stream. */
data class Thought(val text: String, val open: Boolean, val from: Long? = null) : WorkStep

/**
 * What a bot does for one answer beside writing it, in the order it happened. An answer waits while this goes on,
 * and one that says nothing of it looks frozen. Pure; no Android.
 */
data class BotWork(val steps: List<WorkStep> = emptyList(), /** The server makes room in a long chat before it goes on. */ val tidying: Boolean = false) {
    val tools: List<ToolUse> get() = steps.filterIsInstance<ToolUse>()
    val tool: ToolUse? get() = tools.lastOrNull { it.running }
    val thought: Thought? get() = (steps.lastOrNull() as? Thought)?.takeIf { it.open }

    fun after(tool: AssistantFrame.Tool): BotWork {
        // A call the model is still writing down has no id; the one that begins next is that call.
        val known = settled().steps.filterNot { it is ToolUse && it.id.isEmpty() }
        val old = known.indexOfFirst { it is ToolUse && it.id == tool.id }
        val before = known.getOrNull(old) as? ToolUse
        val now = ToolUse(tool.id, tool.name, tool.detail ?: before?.detail, tool.running, tool.took)
        return copy(steps = (if (before == null) known + now else known.toMutableList().also { it[old] = now }).takeLast(MAX_STEPS), tidying = false)
    }

    fun after(piece: AssistantFrame.Thinking): BotWork {
        val last = thought
        if (last == null) return copy(steps = (steps + Thought(piece.text.takeLast(MAX_THOUGHT), open = true, from = piece.at?.seq)).takeLast(MAX_STEPS), tidying = false)
        // A provider that does not stream hands over the whole thought at its end.
        val text = if (piece.whole) piece.text else last.text + piece.text
        return copy(steps = steps.dropLast(1) + last.copy(text = text.takeLast(MAX_THOUGHT)), tidying = false)
    }

    /** Something else began: the thought before it is over. One that said nothing is not kept. */
    fun settled(): BotWork {
        val last = thought ?: return this
        return copy(steps = if (last.text.isBlank()) steps.dropLast(1) else steps.dropLast(1) + last.copy(open = false))
    }

    /** Nothing goes on any more, or nobody can say what does: the line is down or the answer is there. */
    fun ended(): BotWork = settled().let { work ->
        BotWork(work.steps.filterNot { it is ToolUse && it.id.isEmpty() }.map { if (it is ToolUse && it.running) it.copy(running = false) else it })
    }

    /** Without the thoughts the stream tells again from after [seen]; a tool told again is known by its id. */
    fun upTo(seen: Long): BotWork = copy(steps = steps.filterNot { it is Thought && (it.from ?: 0L) > seen })

    /** What was done so far, the most frequent first. */
    fun tally(): List<Pair<ToolKind, Int>> = tools.filterNot { it.running }.groupingBy { ToolKind.of(it.name) }.eachCount().toList().sortedByDescending { it.second }

    companion object {
        private const val MAX_STEPS = 200
        private const val MAX_THOUGHT = 4_000
        private val MARKS = Regex("[*_`#>]+")
        private val SENTENCE = Regex("(?<=[.!?。])\\s+|\\n+")

        /** The last thing said in a thought that is still being written, short enough for a line or two. */
        fun lastSaid(thought: String): String {
            val plain = thought.takeLast(800).replace(MARKS, "").trim()
            val parts = plain.split(SENTENCE).map(String::trim).filter(String::isNotEmpty)
            // One that has only begun says too little; the one before it stays with it for a moment.
            return if (parts.size > 1 && parts.last().length < 16) parts.takeLast(2).joinToString(" ") else parts.lastOrNull().orEmpty()
        }
    }
}

/** What a tool does, in the words of someone watching: while it does it, and counted afterwards. */
enum class ToolKind(@param:StringRes val now: Int, @param:StringRes val done: Int) {
    COMMAND(R.string.tool_command, R.string.tool_command_done),
    CODE(R.string.tool_code, R.string.tool_code_done),
    READ(R.string.tool_read, R.string.tool_read_done),
    WRITE(R.string.tool_write, R.string.tool_write_done),
    WEB(R.string.tool_web, R.string.tool_web_done),
    BROWSER(R.string.tool_browser, R.string.tool_browser_done),
    COMPUTER(R.string.tool_computer, R.string.tool_computer_done),
    LOOK(R.string.tool_look, R.string.tool_look_done),
    IMAGE(R.string.tool_image, R.string.tool_image_done),
    VIDEO(R.string.tool_video, R.string.tool_video_done),
    SPEECH(R.string.tool_speech, R.string.tool_speech_done),
    MEMORY(R.string.tool_memory, R.string.tool_memory_done),
    SKILL(R.string.tool_skill, R.string.tool_skill_done),
    TODO(R.string.tool_todo, R.string.tool_todo_done),
    DELEGATE(R.string.tool_delegate, R.string.tool_delegate_done),
    CRON(R.string.tool_cron, R.string.tool_cron_done),
    OTHER(R.string.tool_other, R.string.tool_other_done);

    companion object {
        fun of(name: String): ToolKind = when {
            name == "execute_code" -> CODE
            name in setOf("terminal", "process", "process_manage", "read_terminal", "close_terminal") -> COMMAND
            name in setOf("write_file", "patch", "edit_file") -> WRITE
            name in setOf("read_file", "search_files", "list_files") -> READ
            name.startsWith("web_") || name == "x_search" -> WEB
            name.startsWith("browser") -> BROWSER
            name == "computer_use" -> COMPUTER
            name.startsWith("vision") || name.startsWith("video_analyze") -> LOOK
            name.startsWith("image_generate") -> IMAGE
            name.startsWith("video_generate") -> VIDEO
            name == "text_to_speech" -> SPEECH
            name == "memory" || name == "session_search" -> MEMORY
            name.startsWith("skill") -> SKILL
            name.startsWith("todo") -> TODO
            name == "delegate_task" -> DELEGATE
            name.startsWith("cronjob") -> CRON
            else -> OTHER
        }
    }
}

/** What the server says of a tool's use, else the name of a tool that its kind does not tell. */
internal val ToolUse.told: String? get() = detail ?: name.replace('_', ' ').takeIf { ToolKind.of(name) == ToolKind.OTHER }
