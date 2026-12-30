package com.hermeswebui.android.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import kotlinx.coroutines.delay

/** What is going on in a few words, for the line under a name. */
internal fun workLabel(work: BotWork?): Int? = when {
    work == null -> null
    work.tidying -> R.string.work_tidying
    work.tool != null -> ToolKind.of(work.tool!!.name).now
    work.thought != null -> R.string.assistant_thinking
    else -> null
}

/**
 * Under an answer that has stopped growing: what the bot is doing meanwhile. [text] is the answer so far; a pause
 * the server says nothing about counts once it has lasted a while.
 */
@Composable
internal fun WorkLine(work: BotWork, text: String, modifier: Modifier = Modifier) {
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(text) {
        paused = false
        delay(PAUSE_MS)
        paused = true
    }
    val busy = workLabel(work) != null || paused
    // What was going on stays said while the line goes away.
    var last by remember { mutableStateOf(work) }
    if (busy) last = work
    val calm = LocalCalmMotion.current
    AnimatedVisibility(busy, modifier, enter = Motion.unfold(calm, Alignment.Top), exit = Motion.fold(calm, Alignment.Top)) {
        WorkNow(last, Modifier.padding(top = 4.dp, end = 28.dp).clip(BlockShape))
    }
}

/**
 * What the bot thinks at this moment, in its own words, or the tool it uses and on what, and what it did so far. Only
 * where the server tells nothing does it say no more than that it thinks. A tap tells all of it.
 */
@Composable
internal fun WorkNow(work: BotWork, modifier: Modifier = Modifier, inset: PaddingValues = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
    var open by rememberSaveable { mutableStateOf(false) }
    val tool = work.tool
    val thought = work.thought?.takeIf { tool == null && !work.tidying }?.let { BotWork.lastSaid(it.text) }.orEmpty()
    val label = stringResource(R.string.work_show)
    Row(
        modifier.then(if (work.steps.isEmpty()) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = label) { open = true }).padding(inset),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TypingDots(Modifier.padding(top = 7.dp), color = Ink.Muted, dot = 5.dp)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // Always two lines high, so the chat does not hop with every sentence.
            if (thought.isNotEmpty()) Text(thought, style = InkType.Label.copy(color = Ink.Text), minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(workLabel(work) ?: R.string.assistant_thinking), style = InkType.Label.copy(color = Ink.Text), maxLines = 1)
                // Of one thing, not of the whole answer: a count that goes on is the sign that this does.
                Seconds(tool?.id ?: work.steps.size)
            }
            tool?.told?.let { Text(it, style = InkType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            tally(work)?.let { Text(stringResource(R.string.work_so_far, it), style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    if (open) WorkSheet(work) { open = false }
}

/** " · 12초", counted from when [of] began. */
@Composable
private fun Seconds(of: Any) {
    val began = remember(of) { System.currentTimeMillis() }
    var now by remember(of) { mutableLongStateOf(began) }
    WhileShown(of) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val seconds = (now - began) / 1_000
    if (seconds >= 2) Text(" · " + stringResource(R.string.work_seconds, seconds.toString()), style = InkType.Meta, maxLines = 1)
}

/** "파일 보기 5 · 명령 실행 2", or null when nothing was done yet. */
@Composable
private fun tally(work: BotWork): String? = work.tally().take(3).map { (kind, times) -> stringResource(kind.done) + " " + times }.takeIf { it.isNotEmpty() }?.joinToString(" · ")

/** Under a finished answer: how much was done for it, and a tap that tells what. Nothing for an answer that took no tool. */
@Composable
internal fun WorkDone(work: BotWork, modifier: Modifier = Modifier) {
    val count = work.tools.size
    if (count == 0) return
    var open by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.work_count, count), style = InkType.Meta, maxLines = 1,
        modifier = modifier.clip(BlockShape).clickable(role = Role.Button, onClickLabel = stringResource(R.string.work_show)) { open = true }.padding(horizontal = 8.dp, vertical = 10.dp))
    if (open) WorkSheet(work) { open = false }
}

/** Everything the bot thought and did for one answer, in order. */
@Composable
private fun WorkSheet(work: BotWork, onDismiss: () -> Unit) = InkSheet(onDismiss) {
    Text(stringResource(R.string.work_title), style = InkType.Title, modifier = Modifier.padding(start = 6.dp))
    tally(work)?.let { Text(it, style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 2.dp)) }
    SelectionContainer(Modifier.padding(top = 12.dp)) {
        LazyColumn(
            Modifier.fillMaxWidth().clip(BlockShape).background(Ink.Fill),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(work.steps) { step ->
                when (step) {
                    is ToolUse -> Column {
                        val kind = ToolKind.of(step.name)
                        val took = step.took?.let { " · " + stringResource(R.string.work_seconds, if (it < 10) "%.1f".format(it) else it.toInt().toString()) }.orEmpty()
                        Text(stringResource(if (step.running) kind.now else kind.done) + took, style = InkType.Label.copy(color = Ink.Text, fontWeight = FontWeight.SemiBold))
                        step.told?.let { Text(it, style = InkType.Meta, modifier = Modifier.padding(top = 2.dp)) }
                    }
                    is Thought -> Text(remember(step.text) { step.text.replace(Regex("[*`#]+"), "").trim() }, style = InkType.Label)
                }
            }
        }
    }
}

private const val PAUSE_MS = 2_500L
