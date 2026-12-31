package com.hermeswebui.android.assistant

import com.hermeswebui.android.assistant.MathTex.Face
import com.hermeswebui.android.assistant.MathTex.Kind
import com.hermeswebui.android.assistant.MathTex.Mark
import com.hermeswebui.android.assistant.MathTex.Node

/** What a formula is drawn with. `x` goes right and `y` down, in pixels. */
internal interface MathPen {
    /** [text] with its baseline at [y]. */
    fun text(text: String, face: Face, size: Float, x: Float, y: Float)

    /** A line through [points] (x, y, x, y, …); a [curve] takes each two after the first as a bend and its end. */
    fun line(points: FloatArray, width: Float, curve: Boolean = false)

    /** What [draw] draws, in another colour. */
    fun tinted(argb: Int, draw: () -> Unit)
}

/** The size of signs: how wide, and how far they reach over and under the baseline as they are drawn. */
internal interface MathType {
    fun measure(text: String, face: Face, size: Float): MathBox.Reach
}

/** A laid out part: [ascent] over and [descent] under its baseline. */
internal class MathBox(val width: Float, val ascent: Float, val descent: Float, val draw: MathPen.(x: Float, y: Float) -> Unit) {
    /** [lean] is how far a slanted sign reaches past its width. */
    data class Reach(val width: Float, val ascent: Float, val descent: Float, val lean: Float = 0f)

    val height get() = ascent + descent
}

/**
 * Sets a formula by the rules TeX goes by, as far as a phone's screen can tell: fractions on the axis, scripts at
 * three quarters of the size, brackets as high as what they hold. [base] is the text size in pixels.
 */
internal class MathLayout(private val type: MathType, private val base: Float) {
    private data class Style(val size: Float, val display: Boolean, val small: Boolean = false)

    fun display(node: Node): MathBox = box(node, Style(base, display = true))

    fun inline(node: Node): MathBox = box(node, Style(base, display = false))

    private fun Style.script() = Style(maxOf(size * 0.72f, base * 0.55f), display = false, small = true)
    private val Style.axis get() = size * 0.26f
    private val Style.rule get() = maxOf(size * 0.05f, 1f)

    private fun blank(width: Float) = MathBox(width, 0f, 0f) { _, _ -> }

    private fun sign(text: String, face: Face, size: Float): MathBox {
        val reach = type.measure(text, face, size)
        return MathBox(reach.width, reach.ascent, reach.descent) { x, y -> text(text, face, size, x, y) }
    }

    private fun box(node: Node, style: Style): MathBox = when (node) {
        is MathTex.Sym -> sign(node.text, node.face, style.size)
        is MathTex.Space -> blank(node.em * style.size)
        is MathTex.Row -> row(node.nodes, style)
        is MathTex.Big -> big(node, style)
        is MathTex.Scripts -> scripts(node, style)
        is MathTex.Frac -> fraction(node, style)
        is MathTex.Root -> root(node, style)
        is MathTex.Fence -> box(node.of, style).let { inner ->
            val reach = maxOf(inner.ascent - style.axis, inner.descent + style.axis) * 2
            beside(listOf(bracket(node.open, reach, style, left = true), inner, bracket(node.close, reach, style, left = false)))
        }
        is MathTex.Delimiter -> bracket(node.text, node.em * style.size, style, left = node.kind != Kind.CLOSE)
        is MathTex.Accent -> accent(node, style)
        is MathTex.Stack -> stack(node, style)
        is MathTex.Grid -> grid(node, style)
        is MathTex.Boxed -> box(node.of, style).let { inner ->
            val pad = style.size * 0.35f
            MathBox(inner.width + pad * 2, inner.ascent + pad, inner.descent + pad) { x, y ->
                val (top, bottom, right) = Triple(y - inner.ascent - pad, y + inner.descent + pad, x + inner.width + pad * 2)
                line(floatArrayOf(x, top, right, top, right, bottom, x, bottom, x, top), style.rule)
                inner.draw(this, x + pad, y)
            }
        }
        is MathTex.Tinted -> box(node.of, style).let { inner -> MathBox(inner.width, inner.ascent, inner.descent) { x, y -> tinted(node.argb) { inner.draw(this, x, y) } } }
    }

    /** Parts on one baseline with no room between them. */
    private fun beside(parts: List<MathBox>): MathBox =
        MathBox(parts.sumOf { it.width.toDouble() }.toFloat(), parts.maxOfOrNull { it.ascent } ?: 0f, parts.maxOfOrNull { it.descent } ?: 0f) { x, y ->
            var at = x
            parts.forEach { part -> part.draw(this, at, y); at += part.width }
        }

    private fun row(nodes: List<Node>, style: Style): MathBox {
        val parts = mutableListOf<MathBox>()
        gaps(nodes, style.small).forEachIndexed { index, gap ->
            if (gap > 0f) parts += blank(gap * style.size)
            parts += box(nodes[index], style)
        }
        return beside(parts)
    }

    private fun big(node: MathTex.Big, style: Style): MathBox {
        if (!node.sign) return sign(node.text, Face.UPRIGHT, style.size)
        val glyph = sign(node.text, Face.UPRIGHT, style.size * if (!style.display) 1.15f else if (node.limits) 1.6f else 1.9f)
        // Its middle is on the axis, whatever the font thinks.
        val down = (glyph.ascent - glyph.descent) / 2 - style.axis
        return MathBox(glyph.width, glyph.ascent - down, glyph.descent + down) { x, y -> glyph.draw(this, x, y + down) }
    }

    private fun scripts(node: MathTex.Scripts, style: Style): MathBox {
        val base = box(node.base, style)
        val small = style.script()
        val sup = node.sup?.let { box(it, small) }
        val sub = node.sub?.let { box(it, small) }
        val big = node.base as? MathTex.Big
        if (big != null && big.limits && style.display) return over(base, sup, sub, style.size * 0.16f)
        val tall = big?.sign == true || node.base !is MathTex.Sym
        var up = maxOf(style.size * 0.4f, (sup?.descent ?: 0f) + style.size * 0.12f, if (tall) base.ascent - style.size * 0.32f else 0f)
        var down = maxOf(style.size * 0.17f, (sub?.ascent ?: 0f) - style.size * 0.36f, if (tall) base.descent + style.size * 0.1f else 0f)
        if (sup != null && sub != null) {
            // The two never touch.
            val short = style.rule * 3 - ((up - sup.descent) - (sub.ascent - down))
            if (short > 0) { up += short / 2; down += short / 2 }
        }
        val slant = if (big?.sign == true && !big.limits) style.size * 0.12f else (node.base as? MathTex.Sym)?.let { type.measure(it.text, it.face, style.size).lean } ?: 0f
        val back = if (big?.sign == true) slant else 0f
        val gap = style.size * 0.05f
        val width = base.width + gap + maxOf((sup?.width ?: 0f) + slant, sub?.width ?: 0f)
        return MathBox(width, maxOf(base.ascent, sup?.let { it.ascent + up } ?: 0f), maxOf(base.descent, sub?.let { it.descent + down } ?: 0f)) { x, y ->
            base.draw(this, x, y)
            sup?.draw?.invoke(this, x + base.width + gap + slant, y - up)
            sub?.draw?.invoke(this, x + base.width + gap - back, y + down)
        }
    }

    /** [above] and [below] in the middle over and under [base]. */
    private fun over(base: MathBox, above: MathBox?, below: MathBox?, gap: Float): MathBox {
        val width = maxOf(base.width, above?.width ?: 0f, below?.width ?: 0f)
        return MathBox(width, base.ascent + (above?.let { it.height + gap } ?: 0f), base.descent + (below?.let { it.height + gap } ?: 0f)) { x, y ->
            base.draw(this, x + (width - base.width) / 2, y)
            above?.draw?.invoke(this, x + (width - above.width) / 2, y - base.ascent - gap - above.descent)
            below?.draw?.invoke(this, x + (width - below.width) / 2, y + base.descent + gap + below.ascent)
        }
    }

    private fun fraction(node: MathTex.Frac, around: Style): MathBox {
        val style = when (node.size) { MathTex.Size.AUTO -> around; MathTex.Size.LARGE -> around.copy(display = true); MathTex.Size.SMALL -> around.copy(display = false) }
        val inner = if (style.display) style.copy(display = false) else style.script()
        val top = box(node.top, inner)
        val bottom = box(node.bottom, inner)
        val rule = style.rule
        val room = if (style.display) style.size * 0.2f else style.size * 0.12f
        val pad = style.size * 0.12f
        val width = maxOf(top.width, bottom.width) + pad * 2
        val up = style.axis + rule / 2 + room + top.descent
        val down = -style.axis + rule / 2 + room + bottom.ascent
        val side = style.size * 0.06f
        return MathBox(width + side * 2, up + top.ascent, down + bottom.descent) { x, y ->
            top.draw(this, x + side + (width - top.width) / 2, y - up)
            bottom.draw(this, x + side + (width - bottom.width) / 2, y + down)
            if (node.bar) line(floatArrayOf(x + side, y - style.axis, x + side + width, y - style.axis), rule)
        }
    }

    private fun root(node: MathTex.Root, style: Style): MathBox {
        val inner = box(node.of, style)
        val index = node.index?.let { box(it, style.script().script()) }
        val rule = style.rule
        val high = maxOf(inner.ascent, style.size * 0.72f) + style.size * 0.12f + rule
        val low = maxOf(inner.descent, style.size * 0.08f)
        val hook = style.size * 0.55f
        val lead = maxOf(0f, (index?.width ?: 0f) - hook * 0.45f)
        val pad = style.size * 0.08f
        val shoulder = (high + low) * 0.42f
        val raise = shoulder - low + style.size * 0.1f
        return MathBox(lead + hook + pad + inner.width + pad, maxOf(high, index?.let { it.height + raise } ?: 0f), low) { x, y ->
            val left = x + lead
            line(
                floatArrayOf(left, y + low - shoulder * 0.88f, left + hook * 0.22f, y + low - shoulder, left + hook * 0.5f, y + low - rule, left + hook, y - high + rule / 2, left + hook + pad * 2 + inner.width, y - high + rule / 2),
                rule * 1.1f,
            )
            index?.draw?.invoke(this, left + hook * 0.4f - index.width, y - raise - index.descent)
            inner.draw(this, left + hook + pad, y)
        }
    }

    /** One bracket at least [reach] high, its middle on the axis: a sign of the font while that is high enough, else drawn. */
    private fun bracket(text: String, reach: Float, style: Style, left: Boolean): MathBox {
        if (text.isEmpty() || text == ".") return blank(if (left) style.size * 0.05f else style.size * 0.1f)
        val plain = sign(text, Face.UPRIGHT, style.size)
        if (reach <= style.size * 1.25f || text !in DRAWN) return plain
        val half = reach / 2 + style.size * 0.04f
        val stroke = maxOf(style.size * 0.065f, 1f)
        val wide = style.size * when (text) { "|" -> 0.28f; "‖" -> 0.42f; "{", "}" -> 0.5f; "(", ")" -> minOf(0.36f + reach / style.size * 0.03f, 0.55f); else -> 0.4f }
        return MathBox(wide, half + style.axis, half - style.axis) { x, y ->
            val top = y - style.axis - half
            val bottom = y - style.axis + half
            val middle = (top + bottom) / 2
            // Drawn as the left one of its pair; the right one is its mirror.
            val mirrored = text in ")]}⟩⌉⌋"
            fun at(share: Float) = if (mirrored) x + wide * (1 - share) else x + wide * share
            when (text) {
                "(", ")" -> line(floatArrayOf(at(0.82f), top, at(0.2f), top + half * 0.42f, at(0.2f), middle, at(0.2f), bottom - half * 0.42f, at(0.82f), bottom), stroke, curve = true)
                "[", "]" -> line(floatArrayOf(at(0.8f), top, at(0.3f), top, at(0.3f), bottom, at(0.8f), bottom), stroke)
                "⌈", "⌉" -> line(floatArrayOf(at(0.8f), top, at(0.3f), top, at(0.3f), bottom), stroke)
                "⌊", "⌋" -> line(floatArrayOf(at(0.3f), top, at(0.3f), bottom, at(0.8f), bottom), stroke)
                "⟨", "⟩" -> line(floatArrayOf(at(0.75f), top, at(0.2f), middle, at(0.75f), bottom), stroke)
                "|" -> line(floatArrayOf(at(0.5f), top, at(0.5f), bottom), stroke)
                "‖" -> listOf(0.3f, 0.7f).forEach { line(floatArrayOf(at(it), top, at(it), bottom), stroke) }
                else -> {
                    val bend = minOf(style.size * 0.4f, half / 2)
                    line(floatArrayOf(at(0.85f), top, at(0.5f), top, at(0.5f), top + bend), stroke, curve = true)
                    line(floatArrayOf(at(0.5f), top + bend, at(0.5f), middle - bend), stroke)
                    line(floatArrayOf(at(0.5f), middle - bend, at(0.5f), middle, at(0.15f), middle), stroke, curve = true)
                    line(floatArrayOf(at(0.15f), middle, at(0.5f), middle, at(0.5f), middle + bend), stroke, curve = true)
                    line(floatArrayOf(at(0.5f), middle + bend, at(0.5f), bottom - bend), stroke)
                    line(floatArrayOf(at(0.5f), bottom - bend, at(0.5f), bottom, at(0.85f), bottom), stroke, curve = true)
                }
            }
        }
    }

    private fun accent(node: MathTex.Accent, style: Style): MathBox {
        val inner = box(node.of, style)
        val rule = style.rule
        val unit = style.size
        val gap = unit * 0.12f
        val high = when (node.mark) { Mark.BAR, Mark.OVERLINE, Mark.UNDERLINE, Mark.CANCEL -> rule; Mark.DOT, Mark.DDOT -> unit * 0.1f; Mark.OVERBRACE, Mark.UNDERBRACE -> unit * 0.3f; else -> unit * 0.16f }
        val under = node.mark == Mark.UNDERLINE || node.mark == Mark.UNDERBRACE
        val over = !under && node.mark != Mark.CANCEL
        // A mark on one letter leans with it.
        val lean = if ((node.of as? MathTex.Sym)?.face == Face.ITALIC && over) unit * 0.05f else 0f
        return MathBox(inner.width, inner.ascent + if (over) gap + high else 0f, inner.descent + if (under) gap + high else 0f) { x, y ->
            inner.draw(this, x, y)
            val middle = x + inner.width / 2 + lean
            val half = when (node.mark) { Mark.OVERLINE, Mark.UNDERLINE, Mark.OVERBRACE, Mark.UNDERBRACE, Mark.OVERARROW, Mark.CANCEL -> inner.width / 2; else -> maxOf(inner.width / 2 - unit * 0.04f, unit * 0.18f).coerceAtMost(unit * 1.6f) }
            val (l, r) = middle - half to middle + half
            val floor = y - inner.ascent - gap
            val roof = floor - high
            when (node.mark) {
                Mark.HAT -> line(floatArrayOf(l, floor, middle, roof, r, floor), rule)
                Mark.CHECK -> line(floatArrayOf(l, roof, middle, floor, r, roof), rule)
                Mark.TILDE -> line(floatArrayOf(l, floor, (l + middle) / 2, roof - high * 0.6f, middle, (floor + roof) / 2, (middle + r) / 2, floor + high * 0.6f, r, roof), rule, curve = true)
                Mark.BAR, Mark.OVERLINE -> line(floatArrayOf(l, floor, r, floor), rule)
                Mark.UNDERLINE -> line(floatArrayOf(l, y + inner.descent + gap, r, y + inner.descent + gap), rule)
                Mark.VEC, Mark.OVERARROW -> {
                    val shaft = (floor + roof) / 2
                    line(floatArrayOf(l, shaft, r, shaft), rule)
                    line(floatArrayOf(r - high * 0.8f, roof, r, shaft, r - high * 0.8f, floor), rule)
                }
                Mark.DOT -> text("·", Face.BOLD, unit, middle - type.measure("·", Face.BOLD, unit).width / 2, floor + unit * 0.22f)
                Mark.DDOT -> listOf(-0.13f, 0.13f).forEach { text("·", Face.BOLD, unit, middle + unit * it - type.measure("·", Face.BOLD, unit).width / 2, floor + unit * 0.22f) }
                Mark.CANCEL -> line(floatArrayOf(l, y + inner.descent, r, y - inner.ascent), rule)
                Mark.OVERBRACE, Mark.UNDERBRACE -> {
                    val (near, far) = if (under) y + inner.descent + gap to y + inner.descent + gap + high else floor to roof
                    val mid = (near + far) / 2
                    val bend = minOf(high, half / 2)
                    line(floatArrayOf(l, near, l, mid, l + bend, mid), rule, curve = true)
                    line(floatArrayOf(l + bend, mid, middle - bend, mid), rule)
                    line(floatArrayOf(middle - bend, mid, middle, mid, middle, far), rule, curve = true)
                    line(floatArrayOf(middle, far, middle, mid, middle + bend, mid), rule, curve = true)
                    line(floatArrayOf(middle + bend, mid, r - bend, mid), rule)
                    line(floatArrayOf(r - bend, mid, r, mid, r, near), rule, curve = true)
                }
            }
        }
    }

    private fun stack(node: MathTex.Stack, style: Style): MathBox {
        val small = style.script()
        val (above, below) = node.over?.let { box(it, small) } to node.under?.let { box(it, small) }
        val arrow = node.base is MathTex.Sym && node.base.text in ARROWS
        if (!arrow) return over(box(node.base, style), above, below, style.size * 0.12f)
        // An arrow is as long as what is written on it.
        val long = maxOf(above?.width ?: 0f, below?.width ?: 0f, style.size * 0.9f) + style.size * 0.7f
        val head = style.size * 0.18f
        val double = node.base.text == "⟹"
        val shaft = MathBox(long, style.axis + head, 0f) { x, y ->
            val at = y - style.axis
            val back = node.base.text == "⟵"
            (if (double) listOf(-0.07f, 0.07f) else listOf(0f)).forEach { line(floatArrayOf(x, at + it * style.size, x + long - if (double) head * 0.4f else 0f, at + it * style.size), style.rule) }
            line(if (back) floatArrayOf(x + head, at - head, x, at, x + head, at + head) else floatArrayOf(x + long - head, at - head, x + long, at, x + long - head, at + head), style.rule)
        }
        return over(shaft, above, below, style.size * 0.08f)
    }

    private fun grid(node: MathTex.Grid, style: Style): MathBox {
        val inner = if (node.loose) style.copy(display = true) else style.copy(display = false)
        // `a &= b`: what stands before the sign is in the column before, and still gets its room.
        val cells = node.rows.map { row -> row.mapIndexed { column, cell -> box(if (node.loose && column % 2 == 1) MathTex.Row(listOf(MathTex.Row(emptyList())) + MathTex.parts(cell)) else cell, inner) } }
        val columns = node.aligns.size
        val widths = FloatArray(columns) { column -> cells.maxOf { it.getOrNull(column)?.width ?: 0f } }
        val lefts = FloatArray(columns)
        var width = 0f
        val edge = if (node.bars.isEmpty() && node.lines.isEmpty()) 0f else style.size * 0.45f
        width += edge
        for (column in 0 until columns) {
            width += node.gap(column) * style.size
            lefts[column] = width
            width += widths[column]
        }
        width += edge
        val sep = style.size * if (node.loose) 0.45f else 0.3f
        val ups = cells.map { row -> maxOf(row.maxOf { it.ascent }, style.size * 0.7f) }
        val downs = cells.map { row -> maxOf(row.maxOf { it.descent }, style.size * 0.22f) }
        val height = ups.sum() + downs.sum() + sep * (cells.size - 1) + if (edge > 0f) sep else 0f
        val up = height / 2 + style.axis
        return MathBox(width, up, height - up) { x, y ->
            val top = y - up
            var at = top + if (edge > 0f) sep / 2 else 0f
            cells.forEachIndexed { index, row ->
                if (index in node.lines) line(floatArrayOf(x, at - sep / 2, x + width, at - sep / 2), style.rule)
                val baseline = at + ups[index]
                row.forEachIndexed { column, cell ->
                    val room = widths[column] - cell.width
                    val shift = when (node.aligns[column]) { MathTex.Align.LEFT -> 0f; MathTex.Align.CENTER -> room / 2; MathTex.Align.RIGHT -> room }
                    cell.draw(this, x + lefts[column] + shift, baseline)
                }
                at = baseline + downs[index] + sep
            }
            if (cells.size in node.lines) line(floatArrayOf(x, at - sep / 2, x + width, at - sep / 2), style.rule)
            node.bars.forEach { bar ->
                val place = when { bar == 0 -> x; bar >= columns -> x + width; else -> x + lefts[bar] - node.gap(bar) * style.size / 2 }
                line(floatArrayOf(place, top, place, top + height), style.rule)
            }
        }
    }

    companion object {
        private const val DRAWN = "()[]{}|‖⌈⌉⌊⌋⟨⟩"
        private const val ARROWS = "⟶⟵⟹"
        private const val THIN = 0.17f
        private const val MEDIUM = 0.22f
        private const val THICK = 0.28f

        /** The room in em before each of [nodes], by what stands next to what; hardly any in [small] scripts. */
        fun gaps(nodes: List<Node>, small: Boolean = false): List<Float> {
            val solid = nodes.withIndex().filter { it.value !is MathTex.Space }
            val kinds = arrayOfNulls<Kind>(nodes.size)
            solid.forEachIndexed { index, (place, node) ->
                val kind = MathTex.kindOf(node)
                val before = solid.getOrNull(index - 1)?.let { kinds[it.index] }
                val after = solid.getOrNull(index + 1)?.let { MathTex.kindOf(it.value) }
                // A minus with nothing to take from is a sign of its number.
                val alone = kind == Kind.BIN && (before == null || before == Kind.BIN || before == Kind.OP || before == Kind.REL || before == Kind.OPEN || before == Kind.PUNCT || after == null || after == Kind.REL || after == Kind.CLOSE || after == Kind.PUNCT)
                kinds[place] = if (alone) Kind.ORD else kind
            }
            return nodes.indices.map { index ->
                val here = kinds[index] ?: return@map 0f
                val before = (index - 1 downTo 0).firstNotNullOfOrNull { kinds[it] } ?: return@map 0f
                between(before, here, small)
            }
        }

        private fun between(left: Kind, right: Kind, small: Boolean): Float {
            if (left == Kind.OPEN || right == Kind.CLOSE) return 0f
            return when {
                left == Kind.REL && right == Kind.REL -> 0f
                right == Kind.PUNCT -> 0f
                left == Kind.REL || right == Kind.REL -> if (small) 0f else THICK
                left == Kind.BIN || right == Kind.BIN -> if (small) 0f else MEDIUM
                left == Kind.PUNCT -> if (small) 0f else THIN
                right == Kind.OPEN -> if (left == Kind.INNER && !small) THIN else 0f
                left == Kind.OP || right == Kind.OP -> THIN
                left == Kind.INNER || right == Kind.INNER -> if (small) 0f else THIN
                else -> 0f
            }
        }
    }
}
