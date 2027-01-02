package com.hermeswebui.android.assistant

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How much of the open conversation stays in sight beside the list, as a share of the width. */
private const val PEEK = 0.26f

/** What the list needs for the row above it and the dock under it; on a narrow phone the conversation leaves it that much. */
internal val LIST_LEAST = 236.dp
private val CARD_CORNER = 44.dp

/** Within this much of the way the card has taken on its corners and its shadow. */
private val CARD_LIFT = 72.dp

/** The share of the way that is left when the card counts as arrived. */
private const val NEARLY = 0.06f

private val Settle = Motion.glide(0.5f)

/** True while the conversation is on its way over the list; its messages wait until it is nearly there. */
internal val LocalDeckMoving = compositionLocalOf<State<Boolean>> { mutableStateOf(false) }

/** The pixels the conversation's edge takes from a list of [width]; the list keeps at least [least] of them. */
internal fun peekOf(width: Float, least: Float): Float = maxOf(minOf(width * PEEK, width - least), width * 0.15f)

/** The room a card that goes leaves to the list: [width] pixels, of which the [left] share is still missing. */
internal class ListRoom(val width: Float = 0f, private val left: () -> Float = { 0f }) {
    val share: Float get() = left()
    val missing: Float get() = width * left()
}

internal val LocalListRoom = staticCompositionLocalOf { ListRoom() }

/**
 * For what stands at the right of the list: while the list takes the room of a card that goes, this slides over.
 * What stands in the middle goes half the way, [share]. Nothing is measured on the way.
 */
@Composable
internal fun Modifier.trailing(share: Float = 1f): Modifier {
    val room = LocalListRoom.current
    return graphicsLayer { translationX = -room.missing * share }
}

/** For a text between the two sides: it has its full length already, and its end comes into sight as what follows it moves. */
@Composable
internal fun Modifier.growing(): Modifier {
    val room = LocalListRoom.current
    return drawWithContent { if (room.missing <= 0f) drawContent() else clipRect(right = size.width - room.missing) { this@drawWithContent.drawContent() } }
}

/** Where a released card goes: a clear fling decides, else the half it was let go in. True is open: the list shows. [velocity] is away from the conversation's place. */
internal fun deckOpens(offset: Float, range: Float, velocity: Float, flingAt: Float): Boolean = when {
    velocity > flingAt -> true
    velocity < -flingAt -> false
    else -> offset > range / 2
}

/** The three places a card can be let go to: over the list, beside it, or out of sight. */
internal enum class CardPlace { OVER, ASIDE, AWAY }

/** Where a card that stood aside goes after another pull: from its place at [range] one way leads back over the list, the other out of sight at [width]. */
internal fun cardAfterPull(offset: Float, range: Float, width: Float, velocity: Float, flingAt: Float): CardPlace = when {
    offset <= range -> if (deckOpens(offset, range, velocity, flingAt)) CardPlace.ASIDE else CardPlace.OVER
    deckOpens(offset - range, width - range, velocity, flingAt) -> CardPlace.AWAY
    else -> CardPlace.ASIDE
}

private val LocalCardPull = staticCompositionLocalOf<NestedScrollConnection> { object : NestedScrollConnection {} }

/** For the list's pages: a pull to the right that begins on the [first] of them leads to no other, and pushes the card at the side out of sight. */
@Composable
internal fun Modifier.pushesCard(first: () -> Boolean): Modifier {
    val card = LocalCardPull.current
    val latestFirst by rememberUpdatedState(first)
    return nestedScroll(remember(card) {
        object : NestedScrollConnection by card {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                if (latestFirst()) card.onPostScroll(consumed, available, source) else Offset.Zero
        }
    })
}

/**
 * The chat list with the open conversation as a card over it. Pushed to the right, or sent there, the card uncovers
 * the list at the left and stays partly in sight; a tap on it, or dragging it, brings the conversation back. Another
 * push to the right, on the card or on the list beside it, puts it away ([onAway]). With no conversation to bring back
 * ([resumable] false) the list has the whole width.
 *
 * The card takes on its corners and shadow as it leaves its place, the list comes in from a little behind it,
 * and a released card goes on at the speed of the finger. When a card that stood aside goes for good, the list
 * takes its room as it leaves it. Both sides stay composed once they were seen, so neither has to be built while
 * it moves; the caller keeps what is hidden from following along. [covered] says another screen lies over both.
 */
@Composable
internal fun ChatDeck(
    open: Boolean,
    resumable: Boolean,
    resumeLabel: String,
    onOpen: () -> Unit,
    onResume: () -> Unit,
    onAway: () -> Unit,
    covered: Boolean = false,
    list: @Composable () -> Unit,
    card: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink.Backdrop)) {
        val density = LocalDensity.current
        val calm = LocalCalmMotion.current
        val width = constraints.maxWidth.toFloat()
        val peek = with(density) { peekOf(width, LIST_LEAST.toPx()) }
        val lift = with(density) { CARD_LIFT.toPx() }
        val range = width - peek
        val rest = if (!open) 0f else if (resumable) range else width
        val offset = remember { Animatable(rest) }
        val scope = rememberCoroutineScope()
        // The finger's speed when it let go, for the way that is left.
        val fling = remember { floatArrayOf(0f) }
        LaunchedEffect(rest) {
            val speed = fling[0]
            if (calm) offset.snapTo(rest) else offset.animateTo(rest, Settle, initialVelocity = speed)
        }
        // How much of the list's width the card's edge has, 1 for all of `peek`. The two move as one: in sight the
        // list gives and takes the room with the card, and only out of sight is it simply set. A card on its way
        // over the list leaves the width alone.
        val edge = remember { Animatable(if (resumable) 1f else 0f).apply { updateBounds(0f, 1f) } }
        LaunchedEffect(open, resumable) {
            val share = if (resumable) 1f else 0f
            // The card, which sets off first, has read it by now.
            val speed = fling[0]
            fling[0] = 0f
            if (!open) {
                // Made ready for the way back while nobody sees it and nothing moves.
                snapshotFlow { offset.value }.first { it <= 0f }
                delay(Motion.GLIDE_MS)
            }
            if (calm || offset.value <= 0f) edge.snapTo(share) else edge.animateTo(share, Motion.glide(0.5f / peek), initialVelocity = if (open && !resumable) -speed / peek else 0f)
        }

        // Under the finger the card goes no further than its place at the side; from there another pull takes it on,
        // and the list takes the room as the card leaves it.
        val latestOpen by rememberUpdatedState(open)
        val latestOnResume by rememberUpdatedState(onResume)
        val latestOnAway by rememberUpdatedState(onAway)
        val flingAt = with(density) { 450.dp.toPx() }
        suspend fun move(to: Float) {
            offset.snapTo(to)
            if (latestOpen) edge.snapTo((width - to) / peek)
        }
        fun settle(velocity: Float) {
            scope.launch { offset.animateTo(if (latestOpen) range else 0f, Settle, initialVelocity = velocity) }
            if (latestOpen) scope.launch { edge.animateTo(1f, Motion.glide(0.5f / peek)) }
        }
        fun letGo(from: Float, velocity: Float) = when (cardAfterPull(from, range, width, velocity, flingAt)) {
            CardPlace.OVER -> { fling[0] = velocity; latestOnResume() }
            CardPlace.AWAY -> { fling[0] = velocity; latestOnAway() }
            CardPlace.ASIDE -> settle(velocity)
        }
        val latestAside by rememberUpdatedState(open && resumable && !covered)
        val push = remember(width, peek) {
            object : NestedScrollConnection {
                /** Where the finger on the list has the card; not a number while it has none. */
                private var at = Float.NaN

                private fun pull(by: Float): Offset {
                    val from = at
                    at = (from + by).coerceIn(minOf(range, from), width)
                    val used = at - from
                    val to = at
                    scope.launch { move(to) }
                    // Brought back to its place, it is let go, and the pages have the finger again.
                    if (by < 0f && at <= range) {
                        at = Float.NaN
                        settle(0f)
                    }
                    return Offset(used, 0f)
                }

                override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                    if (at.isNaN() || available.x >= 0f || source != NestedScrollSource.UserInput) Offset.Zero else pull(available.x)

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (!latestAside || available.x <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                    if (at.isNaN()) at = offset.value
                    return pull(available.x)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (at.isNaN()) return Velocity.Zero
                    val from = at
                    at = Float.NaN
                    // The conversation is not brought back from here, however early it was let go.
                    if (latestAside) letGo(maxOf(from, range), available.x)
                    return Velocity(available.x, 0f)
                }
            }
        }

        // The conversation's field keeps the keyboard only while the conversation has the screen: aside or under a page it
        // would stand over what is there instead.
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(open, covered) {
            if (open || covered) {
                focus.clearFocus()
                keyboard?.hide()
            }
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
            fun letGo() = scope.launch { if (calm) back = 0f else animate(back, 0f, animationSpec = Motion.glide()) { value, _ -> back = value } }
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
        val beside by remember { derivedStateOf { edge.value >= 1f } }
        val listRoom = remember(peek) { ListRoom(peek) { edge.value.let { if (it >= 1f) 0f else it } } }
        if (listMade) Box(
            Modifier.align(Alignment.CenterStart).fillMaxHeight()
                .layout { measurable, limits ->
                    // Laid out once for the whole way: from there on what stands at the right only slides, see [trailing].
                    val room = limits.maxWidth - if (beside) peek.roundToInt() else 0
                    val placed = measurable.measure(limits.copy(minWidth = room, maxWidth = room))
                    layout(room, placed.height) { placed.place(0, 0) }
                }
                .graphicsLayer {
                    val behind = 1f - (offset.value / range).coerceIn(0f, 1f)
                    translationX = -behind * size.width * 0.14f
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
        ) { CompositionLocalProvider(LocalListRoom provides listRoom, LocalCardPull provides push) { list() } }
        if (cardMade) {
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
                        translationX = offset.value
                        // It shrinks towards the edge that stays in sight.
                        transformOrigin = TransformOrigin(0f, 0.5f)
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
                        rememberDraggableState { delta -> scope.launch { move((offset.value + delta).coerceIn(0f, if (latestOpen) width else range)) } },
                        Orientation.Horizontal,
                        enabled = !covered && (!open || resumable),
                        onDragStopped = { velocity ->
                            when {
                                latestOpen -> letGo(offset.value, velocity)
                                deckOpens(offset.value, range, velocity, flingAt) -> { fling[0] = velocity; onOpen() }
                                // Let go where it started: nothing changes but the card's place.
                                else -> settle(velocity)
                            }
                        },
                    )
                    .then(if (covered || (open && !resumable)) Modifier.clearAndSetSemantics { } else Modifier),
            ) {
                // Aside, only its edge is there: a screen reader gets the way back to it, not everything in it.
                Box(if (open) Modifier.clearAndSetSemantics { } else Modifier) { CompositionLocalProvider(LocalDeckMoving provides moving) { card() } }
                val press = remember { MutableInteractionSource() }
                // The edge's line stays while the card leaves; only what can be brought back answers a tap.
                if (open) Box(
                    Modifier.fillMaxSize().then(if (Ink.dark) Modifier.border(1.dp, hairline, RoundedCornerShape(CARD_CORNER)) else Modifier).then(
                        if (resumable) Modifier.clickable(press, indication = null, role = Role.Button, onClick = onResume).semantics { contentDescription = resumeLabel }
                        else Modifier
                    ),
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
    val shown by animateFloatAsState(if (ready) 1f else 0f, if (calm) snap() else Motion.glide(), label = "arriving")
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
