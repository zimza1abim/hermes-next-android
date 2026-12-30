package com.hermeswebui.android.assistant

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/*
 * The bots' own faces: a solid soft shape with two round eyes and Hermes's wings. A bot without a
 * picture gets one from its name, always the same one, so a list of bots reads at a glance.
 */

internal enum class MarkShape { CIRCLE, PETAL, SQUIRCLE, CLOVER, HEXAGON, SCALLOP, PEBBLE, GUITAR_PICK }

/** How one bot's face looks. A null [color] is the interface's own ink, kept for the main bot. */
internal data class MarkLook(val shape: MarkShape, val color: Color?)

internal val MarkColors = listOf(
    Color(0xFF2F6BFF), Color(0xFF14B26B), Color(0xFFFF7420), Color(0xFF8A5CF6), Color(0xFFF0384F),
    Color(0xFF0AAFA3), Color(0xFFF2A200), Color(0xFFE83E98), Color(0xFF6E727A),
)

/** The face of the bot named [seed]; null is the main bot. Pure, so a name keeps its face on every device. */
internal fun markLook(seed: String?): MarkLook {
    if (seed == null) return MarkLook(MarkShape.CIRCLE, null)
    var hash = seed.lowercase().fold(-2128831035) { acc, c -> (acc xor c.code) * 16777619 }
    hash = hash xor (hash ushr 15)
    val colour = Math.floorMod(hash, MarkColors.size)
    // The plain circle stays the main bot's.
    val shapes = MarkShape.entries.drop(1)
    val shape = Math.floorMod(hash / MarkColors.size, shapes.size)
    return MarkLook(shapes[shape], MarkColors[colour])
}

/** The outline's distance from the centre at angle [t], about 1. */
private fun MarkShape.radius(t: Float): Float = when (this) {
    MarkShape.CIRCLE -> 1f
    MarkShape.PETAL -> 0.93f + 0.11f * cos(5 * (t + PI.toFloat() / 2))
    MarkShape.CLOVER -> 0.93f + 0.13f * cos(4 * (t + PI.toFloat() / 4))
    MarkShape.SCALLOP -> 0.97f + 0.05f * cos(8 * t)
    // A polygon's edge, softened by averaging it with its circle.
    MarkShape.HEXAGON -> 0.98f + 0.055f * cos(6 * t) + 0.008f * cos(12 * t)
    MarkShape.SQUIRCLE -> superellipse(t + 0.16f, 3.6f) * 0.93f
    MarkShape.PEBBLE -> (1f / kotlin.math.sqrt((cos(t + 0.35f) / 1.06f).pow(2) + (sin(t + 0.35f) / 0.84f).pow(2)))
    MarkShape.GUITAR_PICK -> 0.94f + 0.10f * cos(3 * (t - PI.toFloat() / 2)) - 0.01f * cos(6 * (t - PI.toFloat() / 2))
}

private fun superellipse(t: Float, n: Float): Float =
    (1f / (abs(cos(t)).pow(n) + abs(sin(t)).pow(n)).pow(1f / n))

private fun markPath(shape: MarkShape, center: Offset, radius: Float): Path = Path().apply {
    val steps = 96
    for (i in 0 until steps) {
        val t = 2f * PI.toFloat() * i / steps
        val r = shape.radius(t) * radius
        val x = center.x + r * cos(t)
        val y = center.y + r * sin(t)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** One wing: two feathers fanned from the body's side, turned by [flap] degrees. */
private fun DrawScope.wing(root: Offset, unit: Float, left: Boolean, flap: Float, color: Color) {
    val side = if (left) -1f else 1f
    val thick = 0.115f * unit
    fun feather(length: Float, degrees: Float) = rotate((degrees + flap) * side, root) {
        val x = if (left) root.x - length else root.x
        drawRoundRect(color, Offset(x, root.y - thick / 2), Size(length, thick), CornerRadius(thick / 2))
    }
    feather(0.215f * unit, -8f)
    feather(0.25f * unit, -44f)
}

private fun DrawScope.mark(look: MarkLook, ink: Color, onInk: Color, flap: Float, eyesOpen: Float) {
    val unit = size.minDimension
    val body = look.color ?: ink
    val feather = lerp(body, if (look.color == null) onInk else Color.White, if (look.color == null) 0.45f else 0.38f)
    val center = Offset(size.width / 2, size.height / 2 + 0.03f * unit)
    val radius = 0.355f * unit
    wing(Offset(center.x - 0.26f * unit, center.y - 0.11f * unit), unit, left = true, flap = flap, color = feather)
    wing(Offset(center.x + 0.26f * unit, center.y - 0.11f * unit), unit, left = false, flap = flap, color = feather)
    drawPath(markPath(look.shape, center, radius), body)
    val eye = 0.052f * unit
    val tall = (eye * 2.5f * eyesOpen).coerceAtLeast(eye * 0.5f)
    val eyeColor = if (look.color == null) onInk else Color.White
    listOf(-1f, 1f).forEach { side ->
        drawRoundRect(
            eyeColor,
            topLeft = Offset(center.x + side * 0.098f * unit - eye, center.y - 0.015f * unit - tall / 2),
            size = Size(eye * 2, tall),
            cornerRadius = CornerRadius(eye),
        )
    }
}

/** The face of the bot named [seed] as a picture of [px] pixels on [ground], for where nothing composes: a notification. */
internal fun markPicture(seed: String?, px: Int, ground: Color = Color(0xFFF1F1F0)): ImageBitmap {
    val picture = ImageBitmap(px, px)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(picture), Size(px.toFloat(), px.toFloat())) {
        drawRect(ground)
        mark(markLook(seed), ink = Color(0xFF0B0B0B), onInk = Color.White, flap = 0f, eyesOpen = 1f)
    }
    return picture
}

/** The face of the bot named [seed] (null: the main bot). It flaps and blinks while [working]. [ink] and [onInk] colour the main bot. */
@Composable
internal fun HermesMark(
    seed: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    working: Boolean = false,
    ink: Color = Ink.Primary,
    onInk: Color = Ink.OnPrimary,
) {
    val look = remember(seed) { markLook(seed) }
    val beat = if (working && !LocalCalmMotion.current) {
        rememberInfiniteTransition(label = "mark").animateFloat(0f, 1f, infiniteRepeatable(tween(2_400, easing = LinearEasing)), label = "beat")
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    // Read while drawing only: a frame redraws this one canvas and composes nothing.
    Canvas(modifier.size(size)) {
        val t = beat.value
        val flap = -14f * sin(t * 6f * 2f * PI.toFloat())
        // One quick blink a cycle.
        val blink = (abs(t - 0.82f) / 0.035f).coerceIn(0f, 1f)
        mark(look, ink, onInk, flap = if (t == 0f) 0f else flap, eyesOpen = blink)
    }
}

/** A bot's picture in a circle, or its [HermesMark] when it has none. [seed] is the bot's name, null for the main bot. */
@Composable
internal fun BotAvatar(image: ImageBitmap?, size: Dp, modifier: Modifier = Modifier, seed: String? = null, working: Boolean = false) {
    if (image != null) {
        Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.size(size).clip(CircleShape).background(Ink.Fill))
    } else {
        HermesMark(seed, size, modifier, working)
    }
}
