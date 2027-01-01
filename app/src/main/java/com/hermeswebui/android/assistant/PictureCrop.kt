package com.hermeswebui.android.assistant

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * The square that is taken from a picture of [width] by [height]: [zoom] 1 is the largest one inside it, more is closer,
 * and less leaves white around it. [x] and [y] are its middle, in the picture's own points.
 */
internal data class Crop(val width: Int, val height: Int, val zoom: Float = 1f, val x: Float = width / 2f, val y: Float = height / 2f) {
    val side: Float get() = minOf(width, height) / zoom
    val left: Float get() = x - side / 2
    val top: Float get() = y - side / 2

    /** As far as the whole picture fits into the circle. */
    val least: Float get() = minOf(width, height).toFloat() / maxOf(width, height) * IN_CIRCLE

    /** [by] times closer around a point that stands [atX], [atY] of the square's side from its left and top, which stays where it is. */
    fun zoomed(by: Float, atX: Float = 0.5f, atY: Float = 0.5f): Crop {
        val next = (zoom * by).coerceIn(least, MOST)
        val then = minOf(width, height) / next
        return copy(zoom = next, x = left + atX * side - (atX - 0.5f) * then, y = top + atY * side - (atY - 0.5f) * then).held()
    }

    /** The picture drawn along by these parts of the square's side. */
    fun moved(byX: Float, byY: Float): Crop = copy(x = x - byX * side, y = y - byY * side).held()

    /** No edge of the picture comes in where the picture is large enough; where it is not, it stands in the middle. */
    private fun held(): Crop {
        fun hold(at: Float, length: Int) = if (side >= length) length / 2f else at.coerceIn(side / 2, length - side / 2)
        return copy(x = hold(x, width), y = hold(y, height))
    }

    companion object {
        const val MOST = 8f
        private const val IN_CIRCLE = 0.7f
    }
}

/** Lets the user choose what of [picture] becomes a bot's round face: two fingers or the slider for the size, one to move it. */
@Composable
internal fun PictureCropPage(picture: Bitmap, onCancel: () -> Unit, onDone: (Crop) -> Unit) {
    val image = remember(picture) { picture.asImageBitmap() }
    var crop by remember(picture) { mutableStateOf(Crop(picture.width, picture.height)) }
    val shade = Ink.Canvas.copy(alpha = 0.72f)
    val edge = Ink.Muted
    val view = stringResource(R.string.crop_view)
    val sizeLabel = stringResource(R.string.crop_size)
    BackHandler(onBack = onCancel)
    // Nothing under it is to be touched through it.
    Column(
        Modifier.fillMaxSize().background(Ink.Canvas).pointerInput(Unit) { detectTapGestures { } }.safeDrawingPadding().padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.crop_title), style = InkType.Title)
        Text(stringResource(R.string.crop_hint), style = InkType.Label, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.widthIn(max = 460.dp).aspectRatio(1f).clip(RoundedCornerShape(28.dp)).background(Color.White)
                    .semantics { contentDescription = view }
                    .pointerInput(picture) {
                        detectTransformGestures { at, pan, zoom, _ -> crop = crop.zoomed(zoom, at.x / size.width, at.y / size.height).moved(pan.x / size.width, pan.y / size.height) }
                    }
                    .pointerInput(picture) {
                        // Twice on a place brings it closer, and twice again all of it back.
                        detectTapGestures(onDoubleTap = { at -> crop = if (crop.zoom > 1.01f) Crop(picture.width, picture.height) else crop.zoomed(2.5f, at.x / size.width, at.y / size.height) })
                    },
            ) {
                val scale = size.width / crop.side
                drawImage(
                    image, dstOffset = IntOffset((-crop.left * scale).roundToInt(), (-crop.top * scale).roundToInt()),
                    dstSize = IntSize((picture.width * scale).roundToInt(), (picture.height * scale).roundToInt()), filterQuality = FilterQuality.Medium,
                )
                drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(0f, 0f, size.width, size.height)); addOval(Rect(0f, 0f, size.width, size.height)) }, shade)
                drawCircle(edge, radius = size.width / 2 - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
            }
        }
        Row(Modifier.widthIn(max = 460.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            InputAction(stringResource(R.string.crop_smaller), Color.Transparent, onClick = { crop = crop.zoomed(1 / STEP) }) { Icon(Icons.Rounded.Remove, null, tint = Ink.Text, modifier = Modifier.size(24.dp)) }
            // By doublings, so that each part of the way does as much.
            Slider(
                ln(crop.zoom), { crop = crop.zoomed(exp(it) / crop.zoom) }, valueRange = ln(crop.least)..ln(Crop.MOST),
                colors = SliderDefaults.colors(thumbColor = Ink.Primary, activeTrackColor = Ink.Primary, inactiveTrackColor = Ink.FillStrong),
                modifier = Modifier.weight(1f).semantics { contentDescription = sizeLabel },
            )
            InputAction(stringResource(R.string.crop_larger), Color.Transparent, onClick = { crop = crop.zoomed(STEP) }) { Icon(Icons.Rounded.Add, null, tint = Ink.Text, modifier = Modifier.size(24.dp)) }
        }
        Row(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(stringResource(R.string.crop_cancel), filled = false, modifier = Modifier.weight(1f), onClick = onCancel)
            PillButton(stringResource(R.string.crop_done), filled = true, modifier = Modifier.weight(1f)) { onDone(crop) }
        }
    }
}

private const val STEP = 1.25f
