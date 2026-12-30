package com.hermeswebui.android.assistant

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer

/**
 * Movements that never skip. Building a page takes longer than a frame, and that is just when it sets off: by the
 * phone's clock the page would then appear in the middle of its way. Here a late frame counts for no more than a
 * frame and a half, so the page sets off a moment later and is seen all the way. Where every frame is late, as
 * under a call's light on an old phone, that would only drag: a movement is never held up by more than a quarter
 * of a second in all.
 */
internal object SteadyFrames {
    /** For every window from now on. Called once, when the app starts; a test puts a clock of its own in its place. */
    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    fun install() = WindowRecomposerPolicy.setFactory { window ->
        window.createLifecycleAwareWindowRecomposer(SteadyFrameClock(requireNotNull(AndroidUiDispatcher.Main[MonotonicFrameClock])))
    }
}

private class SteadyFrameClock(private val frames: MonotonicFrameClock) : MonotonicFrameClock {
    private val time = SteadyTime()
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R = frames.withFrameNanos { onFrame(time.at(it)) }
}

/** The time movements go by: the phone's, less what a frame is late. */
internal class SteadyTime {
    private var real = 0L
    private var shown = 0L

    /** How long movements were held up lately. Frames that are on time make it good again. */
    private var held = 0L

    /** The time of the frame drawn at [now]. All that moves asks for it once per frame and gets the same answer. */
    fun at(now: Long): Long {
        val past = now - real
        real = now
        val hold = (past - MOST_NS).coerceIn(0L, HOLD_NS - held)
        held = if (past > MOST_NS) held + hold else maxOf(0L, held - past)
        shown += past - hold
        return shown
    }

    private companion object {
        /** One and a half of the slowest screens' frames; a [Motion.glide] makes an eighth of its way in it at most. */
        const val MOST_NS = 25_000_000L
        const val HOLD_NS = 250_000_000L
    }
}
