package com.hermeswebui.android.assistant

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp

/**
 * How the app moves. There are three kinds of movement and no others, so all that moves on a screen sets off
 * together and comes to rest together:
 *  - [glide] is for what travels: screens, the conversation's card, pages, sheets, a list sent to its end;
 *  - [quick] is for what changes where it stands: a part that folds out, a fade, a colour;
 *  - [touch] is for what is under the finger, and gives a little.
 *
 * They are springs and not durations: a movement that is interrupted goes on from where it is, at the speed it
 * has. Only loops (dots, spinners) and the call's light and captions keep a timing of their own. `MotionTest`
 * holds the screens to this and the window transitions in `res/anim` to the same curve.
 */
internal object Motion {
    /** How far, as a share of the width, a screen steps back under the one that comes over it, and how much of it stays bright. */
    const val ASIDE = 0.16f
    const val DIMMED = 0.5f

    /** After this a [glide] is at rest to the eye. */
    const val GLIDE_MS = 500L

    /** [threshold] is the difference nobody sees; for a way in pixels, half of one. */
    fun <T> glide(threshold: T? = null): SpringSpec<T> = spring(1f, stiffness(GLIDE_S), threshold)
    fun <T> quick(threshold: T? = null): SpringSpec<T> = spring(1f, stiffness(0.28f), threshold)
    fun <T> touch(threshold: T? = null): SpringSpec<T> = spring(0.75f, stiffness(0.26f), threshold)

    /** A part that opens between others, from the edge it hangs on. */
    fun unfold(calm: Boolean, from: Alignment.Vertical = Alignment.Bottom): EnterTransition =
        if (calm) EnterTransition.None else fadeIn(quick()) + expandVertically(quick(IntSize.VisibilityThreshold), expandFrom = from)

    fun fold(calm: Boolean, towards: Alignment.Vertical = Alignment.Bottom): ExitTransition =
        if (calm) ExitTransition.None else fadeOut(quick()) + shrinkVertically(quick(IntSize.VisibilityThreshold), shrinkTowards = towards)

    /** One thing in the place of another. */
    fun swap(calm: Boolean): ContentTransform =
        if (calm) EnterTransition.None togetherWith ExitTransition.None else ContentTransform(fadeIn(quick()), fadeOut(quick()), sizeTransform = null)

    /** A control that comes up over the content, and goes again. */
    fun rise(calm: Boolean): EnterTransition = if (calm) EnterTransition.None else fadeIn(quick()) + scaleIn(quick(), initialScale = 0.8f)
    fun sink(calm: Boolean): ExitTransition = if (calm) ExitTransition.None else fadeOut(quick()) + scaleOut(quick(), targetScale = 0.8f)

    /** A page over the one before: in from the right when it leads [deeper], and out the same way. */
    fun page(deeper: Boolean, calm: Boolean): ContentTransform {
        if (calm) return EnterTransition.None togetherWith ExitTransition.None
        val way = glide(IntOffset.VisibilityThreshold)
        return if (deeper) ContentTransform(
            slideInHorizontally(way) { it },
            slideOutHorizontally(way) { -(it * ASIDE).toInt() } + fadeOut(glide(), targetAlpha = DIMMED),
            targetContentZIndex = 1f,
        ) else ContentTransform(
            slideInHorizontally(way) { -(it * ASIDE).toInt() } + fadeIn(glide(), initialAlpha = DIMMED),
            slideOutHorizontally(way) { it },
            targetContentZIndex = -1f,
        )
    }

    /** A page let go by the finger goes the rest of its way like one that was sent. */
    @Composable
    fun paging(state: PagerState): TargetedFlingBehavior = PagerDefaults.flingBehavior(state, snapAnimationSpec = glide(1f))
}

/** Goes to [page] at the app's own pace. The pages may become wider or narrower on the way: it still ends at [page] and not beside it. */
internal suspend fun PagerState.glideTo(page: Int, calm: Boolean) {
    if (calm) return scrollToPage(page)
    scroll {
        updateTargetPage(page)
        // Pages that are only passed are not built.
        if (abs(page - currentPage) > 2) updateCurrentPage(if (page > currentPage) page - 1 else page + 1)
        glideAlong { (page - currentPage - currentPageOffsetFraction) * (layoutInfo.pageSize + layoutInfo.pageSpacing) }
        updateCurrentPage(page)
    }
}

/** Sends the list to its start as one movement that slows down into place, from however far. */
internal suspend fun LazyListState.glideToStart(calm: Boolean) {
    if (calm) return scrollToItem(0)
    // What is far off is not passed row by row: building all of it on the way would make the way stutter.
    if (firstVisibleItemIndex > FAR) scrollToItem(FAR)
    scroll { glideAlong { -toStart() } }
}

/**
 * A list that stands at its top stays there when something new comes before its [first] item. By itself it would keep
 * the item it showed in its place, and what came would be out of sight above it. Further down nothing is moved.
 */
@Composable
internal fun StayAtTop(list: LazyListState, first: Any?) {
    val before = remember { arrayOf(first) }
    if (before[0] == first) return
    before[0] = first
    if (Snapshot.withoutReadObservation { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }) list.requestScrollToItem(0)
}

/** Sends the list to its end. A last item taller than the view stops at its beginning when [reading] starts there. */
internal suspend fun LazyListState.glideToEnd(calm: Boolean, reading: Boolean = false) {
    val last = layoutInfo.totalItemsCount - 1
    if (last < 0) return
    if (calm) return scrollToItem(last, if (reading) 0 else Int.MAX_VALUE / 2)
    if (last - (layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: last) > FAR) scrollToItem(last - FAR)
    scroll { glideAlong { toEnd(reading) } }
}

/** More items than this are not worth passing one by one. */
private const val FAR = 14

private const val GLIDE_S = 0.42f

/** A spring by the time it takes to answer, in seconds, the way iOS names them. */
private fun stiffness(response: Float): Float = (2 * PI / response).let { (it * it).toFloat() }

/**
 * What is left of a way of [left] at [now], when that much was left at [before]; both in seconds since a glide set
 * off. The length of a way can change under way, for a list is only guessed until its end is in sight, so it is
 * asked for anew with every frame and a better answer bends the movement instead of breaking it.
 */
internal fun glideLeft(left: Float, before: Float, now: Float): Float {
    val w = (2 * PI / GLIDE_S).toFloat()
    return left * (1 + w * now) / (1 + w * before) * exp(-w * (now - before))
}

/** Scrolls until [left], signed towards the end, is used up. A touch takes over at any time. */
private suspend fun ScrollScope.glideAlong(left: () -> Float) {
    val start = withFrameNanos { it }
    var before = 0f
    while (true) {
        val now = withFrameNanos { it - start } / 1e9f
        val way = left()
        if (way > -1f && way < 1f) break
        if (scrollBy(way - glideLeft(way, before, now)) == 0f) break
        before = now
    }
}

private fun LazyListState.itemPitch(): Float = layoutInfo.run {
    if (visibleItemsInfo.isEmpty()) 0f else visibleItemsInfo.sumOf { it.size }.toFloat() / visibleItemsInfo.size + mainAxisItemSpacing
}

private fun LazyListState.toStart(): Float = firstVisibleItemIndex * itemPitch() + firstVisibleItemScrollOffset

private fun LazyListState.toEnd(reading: Boolean): Float {
    val last = layoutInfo.visibleItemsInfo.lastOrNull() ?: return 0f
    val end = (layoutInfo.totalItemsCount - 1 - last.index) * itemPitch() + last.offset + last.size + layoutInfo.afterContentPadding - layoutInfo.viewportEndOffset
    return if (reading && last.index == layoutInfo.totalItemsCount - 1) minOf(end, last.offset.toFloat()) else end
}
