package com.hermeswebui.android.assistant

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Signs as this phone draws them. Words in a formula are in the font the app is read in. Main thread only. */
private class PhoneType(words: Typeface) : MathType {
    private val faces = mapOf(
        MathTex.Face.ITALIC to Typeface.create(Typeface.SERIF, Typeface.ITALIC), MathTex.Face.UPRIGHT to Typeface.SERIF,
        MathTex.Face.BOLD to Typeface.create(Typeface.SERIF, Typeface.BOLD), MathTex.Face.TEXT to words, MathTex.Face.MONO to Typeface.MONOSPACE,
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val bounds = Rect()

    fun paint(face: MathTex.Face, size: Float): Paint = paint.apply { typeface = faces[face]; textSize = size }

    override fun measure(text: String, face: MathTex.Face, size: Float): MathBox.Reach {
        val paint = paint(face, size)
        val width = paint.measureText(text)
        paint.getTextBounds(text, 0, text.length, bounds)
        return MathBox.Reach(width, -bounds.top.toFloat(), bounds.bottom.toFloat(), lean = maxOf(0f, bounds.right - width))
    }

    /** How far over the baseline the middle of a line of words is, where a drawing between them is put. */
    fun middle(size: Float): Float = paint(MathTex.Face.TEXT, size).fontMetrics.let { -(it.ascent + it.descent) / 2 }
}

private class ScreenPen(private val scope: DrawScope, private val type: PhoneType, private var color: Color) : MathPen {
    override fun text(text: String, face: MathTex.Face, size: Float, x: Float, y: Float) =
        scope.drawIntoCanvas { it.nativeCanvas.drawText(text, x, y, type.paint(face, size).also { paint -> paint.color = color.toArgb() }) }

    override fun line(points: FloatArray, width: Float, curve: Boolean) {
        val path = Path().apply {
            moveTo(points[0], points[1])
            if (curve) for (i in 2 until points.size step 4) quadraticTo(points[i], points[i + 1], points[i + 2], points[i + 3])
            else for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
        }
        scope.drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    override fun tinted(argb: Int, draw: () -> Unit) {
        val before = color
        color = Color(argb)
        draw()
        color = before
    }
}

@Composable
private fun rememberType(): PhoneType {
    val resolver = LocalFontFamilyResolver.current
    val family = InkType.Body.fontFamily
    return remember(resolver, family) { PhoneType(resolver.resolve(family).value as? Typeface ?: Typeface.DEFAULT) }
}

@Composable
private fun Drawn(box: MathBox, type: PhoneType, color: Color, words: String, modifier: Modifier, baseline: Float = box.ascent) =
    Canvas(modifier.semantics { contentDescription = words }) { box.draw(ScreenPen(this, type, color), 0f, baseline) }

/** A formula on lines of its own, in the middle; one wider than its bubble is moved sideways. */
@Composable
internal fun FormulaBlock(tex: String, color: Color = Ink.Text) {
    val type = rememberType()
    val density = LocalDensity.current
    val size = with(density) { 18.sp.toPx() }
    val node = remember(tex) { MathTex.parse(tex) }
    val box = remember(node, type, size) { MathLayout(type, size).display(node) }
    val words = remember(node) { MathTex.linear(node) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Drawn(box, type, color, words, with(density) { Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 3.dp).size(box.width.toDp(), box.height.toDp()) })
    }
}

/** The drawings that stand between the words of [text] (`AssistantMarkdown` leaves a place for each), and whether one is higher than a line. */
@Composable
internal fun formulasIn(text: AnnotatedString, style: TextStyle): Pair<Map<String, InlineTextContent>, Boolean> {
    val places = remember(text) { text.getStringAnnotations(AssistantMarkdown.FORMULA_TAG, 0, text.length).map { it.item }.distinct() }
    if (places.isEmpty()) return emptyMap<String, InlineTextContent>() to false
    val type = rememberType()
    val density = LocalDensity.current
    val size = with(density) { style.fontSize.toPx() }
    val line = with(density) { style.lineHeight.toPx() }
    val color = style.color
    return remember(places, type, size, line, color, density) {
        val middle = type.middle(size)
        // One formula has a place for each of its drawings; it is read once.
        val read = HashMap<String, List<MathTex.Node>>()
        var high = false
        places.associateWith { place ->
            val part = read.getOrPut(place.substringAfter(':')) { MathTex.parts(MathTex.parse(place.substringAfter(':'))) }.getOrNull(place.substringBefore(':').toInt()) ?: MathTex.Row(emptyList())
            val box = MathLayout(type, size).inline(part)
            // The place is put with its middle on the middle of the line, so it reaches as far up as down.
            val half = maxOf(box.ascent - middle, box.descent + middle) + size * 0.06f
            if (half * 2 > line) high = true
            val words = MathTex.linear(part)
            with(density) {
                InlineTextContent(Placeholder((box.width + size * 0.04f).toSp(), (half * 2).toSp(), PlaceholderVerticalAlign.TextCenter)) {
                    Drawn(box, type, color, words, Modifier.size(box.width.toDp(), (half * 2).toDp()), baseline = half + middle)
                }
            }
        } to high
    }
}
