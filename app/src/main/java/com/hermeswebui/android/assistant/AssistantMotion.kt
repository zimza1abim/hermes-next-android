package com.hermeswebui.android.assistant

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Motion rule for this file: a value that changes every frame is read only while drawing (inside
 * `graphicsLayer {}`, `drawBehind {}` or a Canvas), never while composing. A frame of animation then
 * redraws one small layer and recomposes nothing, which is what keeps the panel smooth at 120 Hz.
 */

/** True when the system's animation scale is off: movement stops, state changes stay. */
internal val LocalCalmMotion = staticCompositionLocalOf { false }

/** The app's own picture in a circle; an ink arc runs around it while something is on its way. */
@Composable
internal fun AssistantAvatar(working: Boolean, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val turn = if (working && !LocalCalmMotion.current) {
        rememberInfiniteTransition(label = "avatar").animateFloat(0f, 360f, infiniteRepeatable(tween(1_100, easing = LinearEasing)), label = "turn")
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    val ink = Ink.Primary
    Box(
        modifier.size(size).drawBehind {
            if (!working) return@drawBehind
            val stroke = 2.5.dp.toPx()
            drawArc(
                ink, startAngle = turn.value - 90f, sweepAngle = 100f, useCenter = false,
                topLeft = Offset(stroke / 2, stroke / 2), size = Size(this.size.width - stroke, this.size.height - stroke),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.assistant_avatar),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.padding(if (working) 4.dp else 0.dp).size(size).clip(CircleShape).background(Color.White),
        )
    }
}

/** The link's status dot; it blinks while something is in progress. */
@Composable
internal fun StatusDot(color: Color, blinking: Boolean, size: Dp = 7.dp) {
    val alpha = if (blinking && !LocalCalmMotion.current) {
        rememberInfiniteTransition(label = "dot")
            .animateFloat(1f, 0.25f, infiniteRepeatable(tween(620), RepeatMode.Reverse), label = "blink")
    } else {
        remember { mutableFloatStateOf(1f) }
    }
    Box(Modifier.size(size).graphicsLayer { this.alpha = alpha.value }.clip(CircleShape).background(color))
}

/** Something is being read: three dots and what is going on. */
@Composable
internal fun LoadingIndicator(modifier: Modifier = Modifier, label: String = stringResource(R.string.menu_loading)) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TypingDots()
        Text(label, style = InkType.Label, maxLines = 1, modifier = Modifier.padding(start = 10.dp))
    }
}

/** The bot is thinking, or using [tool] before it has said anything: its own face beats its wings beside a bubble with three dots. */
@Composable
internal fun ThinkingIndicator(face: Boolean = true, tool: ToolUse? = null) {
    val bot = LocalBot.current
    val label = stringResource(tool?.let { ToolWork.label(it.name) } ?: R.string.assistant_thinking)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (face) BotAvatar(bot?.image, 34.dp, seed = bot?.seed, working = true)
        Row(
            Modifier.padding(start = if (face) 8.dp else 0.dp).clip(BlockShape).background(Ink.Fill).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = InkType.Label, maxLines = 1)
            TypingDots(Modifier.padding(start = 8.dp), dot = 5.dp)
        }
    }
}

/**
 * The part of [target] to show now. Chunks arrive in bursts; the text on screen flows at a calm,
 * steady pace measured in time, not frames (so a 120 Hz screen is not twice as fast): about
 * [BASE_CPS] characters a second, speeding up gently only when far behind, up to [MAX_CPS].
 * Calm motion shows everything at once.
 *
 * A reveal that cannot go on must never leave the panel on a prefix: a frame that does not arrive (or
 * a silence of [REVEAL_STALL_MS]) shows the rest at once. [RevealPacer] holds that rule and is tested
 * on the JVM.
 */
@Composable
internal fun smoothReveal(key: String, target: String): String {
    val calm = LocalCalmMotion.current
    // Text already there when this first composes (a reopened panel, an item scrolled back into view) is
    // shown at once; only text that arrives later is revealed.
    val reveal = remember(key) { RevealPacer(target) }
    val latest by rememberUpdatedState(target)
    val shown = remember(key) { mutableIntStateOf(target.length) }
    LaunchedEffect(key, calm) {
        if (calm) {
            snapshotFlow { latest }.collect { current ->
                reveal.showAll(current)
                shown.intValue = reveal.shown
            }
            return@LaunchedEffect
        }
        while (true) {
            if (!reveal.behind(latest)) {
                // Caught up: sleep until more text arrives rather than asking for a frame every 16 ms.
                snapshotFlow { latest }.first { it != reveal.target }
                // A minute of the model thinking is not a stall, so the pacing starts again from now.
                reveal.resume(monotonicMs())
                continue
            }
            // A frame clock that stops must not hold the text hostage; the tick below gives up waiting.
            withTimeoutOrNull(REVEAL_STALL_MS) { withFrameNanos { it } }
            reveal.tick(latest, monotonicMs())
            shown.intValue = reveal.shown
        }
    }
    return target.take(shown.intValue.coerceAtMost(target.length))
}

/** The clock the reveal paces against; monotonic, so a wall-clock change cannot jump or stall it. */
private fun monotonicMs(): Long = System.nanoTime() / 1_000_000

/**
 * The typewriter pacing of [smoothReveal], pure so its stalls are JVM-tested. It is handed the text
 * that has arrived and the monotonic clock, and says how much of the answer is on screen:
 *  - text that arrives later is revealed at a calm, time-based pace;
 *  - a text that replaces the streamed one continues from where the two still agree;
 *  - a text that is shorter than what is already shown appears at once;
 *  - and a reveal that has moved nowhere for [REVEAL_STALL_MS] stops pacing and shows everything, so a
 *    stopped frame clock or a chunk that never arrived can never freeze the panel on a prefix.
 */
internal class RevealPacer(text: String = "") {
    /** Characters on screen. */
    var shown: Int = 0
        private set
    /** The text the pacing has taken in. */
    var target: String = ""
        private set

    private var carry = 0f
    private var lastTickMs = 0L
    private var started = false

    init { showAll(text) }

    /** The part of [target] the screen draws. */
    val visible: String get() = target.take(shown)

    /** True while [text] has characters the screen does not show yet. */
    fun behind(text: String): Boolean = text != target || shown < text.length

    /** Shows all of [text] at once: a reopened panel, calm motion, or a reveal that cannot go on. */
    fun showAll(text: String) {
        target = text
        shown = text.length
        carry = 0f
    }

    /** Pacing starts again from [nowMs]: a long quiet wait for the next chunk is not a stall. */
    fun resume(nowMs: Long) {
        lastTickMs = nowMs
        started = true
        carry = 0f
    }

    /** Takes in the text that has arrived and paces one frame; returns the characters on screen. */
    fun tick(text: String, nowMs: Long): Int {
        if (!started) {
            lastTickMs = nowMs
            started = true
        }
        commit(text)
        if (shown >= target.length) {
            lastTickMs = nowMs
            carry = 0f
            return shown
        }
        // Nothing moved for a whole stall (no frame, a backgrounded window): do not wait any longer.
        if (nowMs - lastTickMs >= REVEAL_STALL_MS) {
            showAll(target)
            return shown
        }
        val seconds = (nowMs - lastTickMs).coerceIn(0L, 100L) / 1_000f
        lastTickMs = nowMs
        carry += (BASE_CPS + (target.length - shown) * CATCH_UP).coerceAtMost(MAX_CPS) * seconds
        val step = carry.toInt()
        if (step == 0) return shown
        carry -= step
        var next = (shown + step).coerceAtMost(target.length)
        // A surrogate pair is one character: never end the reveal between its halves.
        if (next < target.length && Character.isHighSurrogate(target[next - 1])) next++
        shown = next
        return shown
    }

    /** Takes [text] in, continuing from where it and the text before it still agree. */
    private fun commit(text: String) {
        if (text == target) return
        var at = shown.coerceAtMost(text.length)
        if (at > 0 && !text.regionMatches(0, target, 0, at)) at = text.commonPrefixWith(target).length.coerceAtMost(at)
        shown = at
        target = text
    }
}

/** Characters a second when the text on screen has caught up with what arrived. */
private const val BASE_CPS = 24f
/** Extra characters a second for each character still waiting, so a long burst is not left far behind. */
private const val CATCH_UP = 0.6f
private const val MAX_CPS = 120f
/** A reveal that has moved nowhere for this long shows the rest at once instead of pacing forever. */
internal const val REVEAL_STALL_MS = 2_500L
