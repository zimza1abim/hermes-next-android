package com.hermeswebui.android.assistant

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import kotlinx.coroutines.delay

/** A tool the bot is using right now. [detail] is the server's short word on it: a command, a file, what is searched for. */
data class ToolUse(val id: String, val name: String, val detail: String? = null)

/** What a tool does, in the words of someone watching. */
internal object ToolWork {
    @StringRes
    fun label(name: String): Int = when {
        name == "execute_code" -> R.string.tool_code
        name in setOf("terminal", "process", "process_manage", "read_terminal", "close_terminal") -> R.string.tool_command
        name in setOf("write_file", "patch", "edit_file") -> R.string.tool_write
        name in setOf("read_file", "search_files", "list_files") -> R.string.tool_read
        name.startsWith("web_") || name == "x_search" -> R.string.tool_web
        name.startsWith("browser") -> R.string.tool_browser
        name == "computer_use" -> R.string.tool_computer
        name.startsWith("vision") || name.startsWith("video_analyze") -> R.string.tool_look
        name.startsWith("image_generate") -> R.string.tool_image
        name.startsWith("video_generate") -> R.string.tool_video
        name == "text_to_speech" -> R.string.tool_speech
        name == "memory" || name == "session_search" -> R.string.tool_memory
        name.startsWith("skill") -> R.string.tool_skill
        name.startsWith("todo") -> R.string.tool_todo
        name == "delegate_task" -> R.string.tool_delegate
        name.startsWith("cronjob") -> R.string.tool_cron
        else -> R.string.tool_other
    }

    /** Beside the label: what the server says of it, else the name of a tool the label does not tell. */
    fun detail(tool: ToolUse): String? = tool.detail ?: tool.name.replace('_', ' ').takeIf { label(tool.name) == R.string.tool_other }
}

/**
 * Under an answer that has stopped growing: what the bot is doing meanwhile. Without it an answer that waits
 * for a tool looks frozen. [text] is the answer so far; a pause with no tool counts once it has lasted a while.
 */
@Composable
internal fun WorkLine(tool: ToolUse?, text: String, modifier: Modifier = Modifier) {
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(text) {
        paused = false
        delay(PAUSE_MS)
        paused = true
    }
    // The last tool stays named while the line goes away.
    var last by remember { mutableStateOf(tool) }
    if (tool != null || paused) last = tool
    val calm = LocalCalmMotion.current
    AnimatedVisibility(tool != null || paused, modifier, enter = Motion.unfold(calm, Alignment.Top), exit = Motion.fold(calm, Alignment.Top)) {
        Row(Modifier.padding(start = 8.dp, top = 10.dp, end = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            TypingDots(color = Ink.Muted, dot = 5.dp)
            Text(stringResource(last?.let { ToolWork.label(it.name) } ?: R.string.assistant_thinking), style = InkType.Label, maxLines = 1, modifier = Modifier.padding(start = 10.dp))
            last?.let(ToolWork::detail)?.let {
                Text(" · $it", style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
        }
    }
}

private const val PAUSE_MS = 2_500L
