package com.hermeswebui.android.assistant

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Glass: controls that float over a conversation let it show through, blurred. The conversation is
 * recorded into one layer while it draws, and each piece of glass draws the part of that layer behind
 * it through a blur. Android 11 and older have no blur, so there the controls are solid [Ink.Raised].
 */

/** What lies behind the glass: the [layer] a conversation is recorded in, and where it is. */
@Stable
internal class Backdrop(val layer: GraphicsLayer) {
    /** Read while drawing only; both ends move together when the whole card slides. */
    var coordinates: LayoutCoordinates? = null
}

/** The backdrop of the conversation being composed; null where nothing scrolls behind the controls. */
internal val LocalBackdrop = compositionLocalOf<Backdrop?> { null }

/** A backdrop to put glass over, or null when this phone cannot blur. */
@Composable
internal fun rememberBackdrop(): Backdrop? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

/** Records what this draws, so glass over it can show it. The glass itself must not be inside. */
internal fun Modifier.backdropSource(backdrop: Backdrop?): Modifier = if (backdrop == null) this else this
    .onGloballyPositioned { backdrop.coordinates = it }
    .drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }

/**
 * A floating control's ground: glass over [LocalBackdrop], else the solid [floating] surface. The fill
 * under the blur is opaque, so what is behind is seen once, blurred, and never sharp through it.
 */
internal fun Modifier.glass(shape: Shape, elevation: Dp = 10.dp): Modifier = composed {
    val backdrop = LocalBackdrop.current
    if (backdrop == null) return@composed floating(shape, elevation)
    val blurred = rememberGraphicsLayer()
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val canvas = Ink.Canvas
    val tint = Ink.Raised.copy(alpha = if (Ink.dark) 0.72f else 0.76f)
    val density = LocalDensity.current
    // Made once: the glass is drawn again with every line that scrolls by.
    val blur = remember(density) { with(density) { 9.dp.toPx() }.let { BlurEffect(it, it, TileMode.Clamp) } }
    shadow(elevation, shape, ambientColor = Ink.Shadow, spotColor = Ink.Shadow)
        .clip(shape)
        .onGloballyPositioned { at[0] = it }
        .drawBehind {
            drawRect(canvas)
            val source = backdrop.coordinates
            val here = at[0]
            if (source != null && here != null && source.isAttached && here.isAttached) {
                val offset = source.localPositionOf(here, Offset.Zero)
                blurred.renderEffect = blur
                blurred.record { translate(-offset.x, -offset.y) { drawLayer(backdrop.layer) } }
                drawLayer(blurred)
            }
            drawRect(tint)
        }
        .border(1.dp, Ink.Hairline, shape)
}

/** The canvas fading in from an edge, so text passing under the floating controls grows faint before it reaches them. */
@Composable
internal fun EdgeFade(height: Dp, modifier: Modifier = Modifier, top: Boolean) {
    val canvas = Ink.Canvas
    Box(modifier.fillMaxWidth().height(height).drawWithCache {
        val stops = arrayOf(0f to canvas.copy(alpha = 0.97f), 0.6f to canvas.copy(alpha = 0.82f), 1f to canvas.copy(alpha = 0f))
        val fade = if (top) Brush.verticalGradient(*stops) else Brush.verticalGradient(*stops, startY = size.height, endY = 0f)
        onDrawBehind { drawRect(fade) }
    })
}
