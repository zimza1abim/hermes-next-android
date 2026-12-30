package com.hermeswebui.android.assistant

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How much of the open conversation stays in sight beside the list. */
private val PEEK = 60.dp
private val CARD_CORNER = 44.dp

/** Within this much of the way the card has taken on its corners and its shadow. */
private val CARD_LIFT = 72.dp

/** The share of the way that is left when the card counts as arrived. */
private const val NEARLY = 0.06f

/** Sets off at once, never swings past its place, and comes to rest slowly. */
private val Settle = spring(dampingRatio = 1f, stiffness = 250f, visibilityThreshold = 0.5f)

/** True while the conversation is on its way over the list; its messages wait until it is nearly there. */
internal val LocalDeckMoving = compositionLocalOf<State<Boolean>> { mutableStateOf(false) }

/** Where a released card goes: a clear fling decides, else the half it was let go in. True is open: the list shows. [velocity] is away from the conversation's place. */
internal fun deckOpens(offset: Float, range: Float, velocity: Float, flingAt: Float): Boolean = when {
    velocity > flingAt -> true
    velocity < -flingAt -> false
    else -> offset > range / 2
}

/**
 * The chat list with the open conversation as a card over it. Opening the list slides the card out to the left
 * and leaves its edge in sight there; a tap on that edge, or dragging it, brings the conversation back. With no
 * conversation open ([resumable] false) the list has the whole width.
 *
 * The card takes on its corners and shadow as it leaves its place, the list comes in from a little behind it,
 * and a released card goes on at the speed of the finger. Both sides stay composed once they were seen, so
 * neither has to be built while it moves; the caller keeps what is hidden from following along. [covered] says
 * another screen lies over both.
 */
@Composable
internal fun ChatDeck(
    open: Boolean,
    resumable: Boolean,
    resumeLabel: String,
    onOpen: () -> Unit,
    onResume: () -> Unit,
    covered: Boolean = false,
    list: @Composable () -> Unit,
    card: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink.Backdrop)) {
        val density = LocalDensity.current
        val calm = LocalCalmMotion.current
        val width = constraints.maxWidth.toFloat()
        val peek = with(density) { PEEK.toPx() }
        val lift = with(density) { CARD_LIFT.toPx() }
        val range = width - peek
        // The list keeps its width while a card slides over it; it only changes while it is what is shown.
        var beside by remember { mutableStateOf(resumable) }
        if (open) beside = resumable
        val rest = if (!open) 0f else if (resumable) range else width
        val offset = remember { Animatable(rest) }
        val scope = rememberCoroutineScope()
        // The finger's speed when it let go, for the way that is left.
        val fling = remember { floatArrayOf(0f) }
        LaunchedEffect(rest) {
            val speed = fling[0]
            fling[0] = 0f
            if (calm) offset.snapTo(rest) else offset.animateTo(rest, Settle, initialVelocity = speed)
        }

        // The other side is built while nothing moves, not in the first frame of its entrance.
        var listMade by remember { mutableStateOf(open) }
        var cardMade by remember { mutableStateOf(!open || resumable) }
        if (open) listMade = true
        if (!open || resumable) cardMade = true
        LaunchedEffect(Unit) {
            delay(900)
            listMade = true
            cardMade = true
        }

        // How far the system's back gesture has come; the card draws back under the finger before it goes.
        var back by remember { mutableFloatStateOf(0f) }
        val latestOnOpen by rememberUpdatedState(onOpen)
        PredictiveBackHandler(enabled = !open && !covered) { events ->
            fun letGo() = scope.launch { if (calm) back = 0f else animate(back, 0f, animationSpec = tween(320, easing = LinearOutSlowInEasing)) { value, _ -> back = value } }
            try {
                events.collect { if (!calm) back = it.progress }
                latestOnOpen()
                letGo()
            } catch (cancelled: CancellationException) {
                letGo()
                throw cancelled
            }
        }

        val backdrop = Ink.Backdrop
        if (listMade) Box(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(if (beside) maxWidth - PEEK else maxWidth)
                .graphicsLayer {
                    val behind = 1f - (offset.value / range).coerceIn(0f, 1f)
                    translationX = behind * size.width * 0.14f
                    scaleX = 1f - 0.03f * behind
                    scaleY = scaleX
                }
                .drawWithContent {
                    // Nothing of it is drawn while the conversation covers it.
                    if (offset.value <= 0f) return@drawWithContent
                    drawContent()
                    val behind = 1f - (offset.value / range).coerceIn(0f, 1f)
                    if (behind > 0f) drawRect(backdrop.copy(alpha = behind * 0.7f))
                }
                .then(if (open && !covered) Modifier else Modifier.clearAndSetSemantics { }),
        ) { list() }
        if (cardMade) {
            val latestOpen by rememberUpdatedState(open)
            val canvas = Ink.Canvas
            val hairline = Ink.Hairline
            val shadow = Ink.Shadow
            // The last stretch is slow and short: the messages may come in with it, instead of after an empty pause.
            val moving = remember(width) { derivedStateOf { !latestOpen && offset.value > width * NEARLY } }
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        val aside = (offset.value / range).coerceIn(0f, 1f)
                        val lifted = maxOf((offset.value / lift).coerceIn(0f, 1f), back)
                        translationX = -offset.value
                        // It shrinks towards the edge that stays in sight.
                        transformOrigin = TransformOrigin(1f, 0.5f)
                        scaleX = 1f - 0.045f * aside - 0.07f * back * (1f - aside)
                        scaleY = scaleX
                        // Flat and square while it fills the screen: no clip and no shadow to pay for.
                        clip = lifted > 0f
                        if (clip) shape = RoundedCornerShape(CARD_CORNER.toPx() * lifted)
                        shadowElevation = 26.dp.toPx() * lifted
                        ambientShadowColor = shadow
                        spotShadowColor = shadow
                    }
                    .drawWithContent {
                        if (offset.value >= width) return@drawWithContent
                        drawRect(canvas)
                        drawContent()
                        // Aside, the conversation steps back behind the list.
                        val shade = (offset.value / range).coerceIn(0f, 1f) * 0.45f
                        if (shade > 0f) drawRect(canvas.copy(alpha = shade))
                    }
                    .draggable(
                        rememberDraggableState { delta -> scope.launch { offset.snapTo((offset.value - delta).coerceIn(0f, range)) } },
                        Orientation.Horizontal,
                        enabled = !covered && (!open || resumable),
                        onDragStopped = { velocity ->
                            val opens = deckOpens(offset.value, range, -velocity, with(density) { 450.dp.toPx() })
                            when {
                                opens && !latestOpen -> { fling[0] = -velocity; onOpen() }
                                !opens && latestOpen -> { fling[0] = -velocity; onResume() }
                                // Let go where it started: nothing changes but the card's place.
                                else -> scope.launch { offset.animateTo(if (latestOpen) range else 0f, Settle, initialVelocity = -velocity) }
                            }
                        },
                    )
                    .then(if (covered || (open && !resumable)) Modifier.clearAndSetSemantics { } else Modifier),
            ) {
                CompositionLocalProvider(LocalDeckMoving provides moving) { card() }
                if (open && resumable) Box(
                    Modifier.fillMaxSize().then(if (Ink.dark) Modifier.border(1.dp, hairline, RoundedCornerShape(CARD_CORNER)) else Modifier)
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onResume)
                        .semantics { contentDescription = resumeLabel },
                )
            }
        }
    }
}

/** [value], or what it was when it was last [live]: what nobody sees does not have to follow every change. */
@Composable
internal fun <T> kept(value: T, live: Boolean): T {
    val box = remember { mutableListOf(value) }
    if (live) box[0] = value
    return box[0]
}

/**
 * The messages of conversation [of], once they are here and the card has nearly arrived: they rise in softly
 * instead of being built in the middle of its way. [waiting] shows meanwhile, but not for a moment too short to read.
 */
@Composable
internal fun Arriving(of: Any?, here: Boolean, waiting: @Composable () -> Unit, content: @Composable () -> Unit) {
    val moving = LocalDeckMoving.current
    val calm = LocalCalmMotion.current
    var ready by remember(of) { mutableStateOf(here && !moving.value) }
    LaunchedEffect(of, here) {
        if (!here || ready) return@LaunchedEffect
        snapshotFlow { moving.value }.first { !it }
        ready = true
    }
    val shown by animateFloatAsState(if (ready) 1f else 0f, if (calm) snap() else tween(300, easing = LinearOutSlowInEasing), label = "arriving")
    if (ready) Box(
        Modifier.fillMaxSize().graphicsLayer {
            alpha = shown
            translationY = (1f - shown) * 16.dp.toPx()
        },
    ) { content() }
    else {
        var late by remember(of) { mutableStateOf(false) }
        LaunchedEffect(of) {
            delay(600)
            late = true
        }
        if (late) waiting()
    }
}
