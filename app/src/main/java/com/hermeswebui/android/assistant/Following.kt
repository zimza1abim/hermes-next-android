package com.hermeswebui.android.assistant

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Keeps a conversation at its end until the user scrolls away from there; back at the end it is kept there again.
 * Only a hand on the list lets go of it. What moves by itself, such as a message coming in, one growing, or the
 * keyboard taking room, never does.
 */
@Stable
internal class Following(private val list: LazyListState) {
    var on by mutableStateOf(true)
        private set
    /** The list is being moved from here and not by the user. */
    private var own by mutableStateOf(false)
    /** The items there were when the end was last in sight; 0 before anything was. */
    private var known = 0

    private data class Place(val more: Boolean, val moving: Boolean, val own: Boolean, val count: Int)

    suspend fun keep(calm: () -> Boolean) = snapshotFlow { Place(list.canScrollForward, list.isScrollInProgress, own, list.layoutInfo.totalItemsCount) }.collect { place ->
        when {
            !place.more -> {
                on = true
                known = place.count
            }
            place.own -> Unit
            place.moving -> on = false
            on -> {
                // Something new comes in as one movement. What only takes room away is made up for at once.
                val new = known in 1 until place.count
                known = place.count
                move { if (new) list.glideToEnd(calm()) else list.scrollToItem(place.count - 1, Int.MAX_VALUE / 2) }
            }
        }
    }

    suspend fun toEnd(calm: Boolean) {
        on = true
        move { list.glideToEnd(calm) }
    }

    private suspend fun move(way: suspend () -> Unit) {
        own = true
        try {
            way()
        } catch (taken: CancellationException) {
            // The user took the list, or another way began; only when all of this ends does it end here too.
            currentCoroutineContext().ensureActive()
        } finally {
            own = false
        }
    }
}

/** [key] is the conversation: each begins at its end. */
@Composable
internal fun rememberFollowing(list: LazyListState, key: Any?): Following {
    val calm = LocalCalmMotion.current
    val following = remember(list, key) { Following(list) }
    LaunchedEffect(following, calm) { following.keep { calm } }
    return following
}
