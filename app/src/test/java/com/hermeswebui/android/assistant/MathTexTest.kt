package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

class MathTexTest {
    private fun linear(tex: String) = MathTex.linear(MathTex.parse(tex))

    /** Every sign half as wide as it is high, on a baseline a quarter up. */
    private val type = object : MathType {
        override fun measure(text: String, face: MathTex.Face, size: Float) = MathBox.Reach(size * 0.5f * text.length, size * 0.7f, size * 0.2f)
    }
    private val layout = MathLayout(type, 20f)
    private fun display(tex: String) = layout.display(MathTex.parse(tex))

    /** Where each sign and line of [tex] is drawn. */
    private fun drawn(tex: String): Pair<List<Triple<String, Float, Float>>, List<FloatArray>> {
        val signs = mutableListOf<Triple<String, Float, Float>>()
        val lines = mutableListOf<FloatArray>()
        val box = display(tex)
        box.draw(object : MathPen {
            override fun text(text: String, face: MathTex.Face, size: Float, x: Float, y: Float) { signs += Triple(text, x, y) }
            override fun line(points: FloatArray, width: Float, curve: Boolean) { lines += points }
            override fun tinted(argb: Int, draw: () -> Unit) = draw()
        }, 0f, 0f)
        return signs to lines
    }

    @Test
    fun `a formula can be read in one line`() {
        mapOf(
            "x = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}" to "x = (−b ± √(b² − 4ac))/2a",
            "\\int_0^{\\infty} e^{-x^2}\\,dx" to "∫₀^∞ e^(−x²)dx",
            "\\lim_{x \\to 0} \\sin x = 0" to "lim_(x → 0) sin x = 0",
            "A = \\begin{pmatrix} a & b \\\\ c & d \\end{pmatrix}" to "A = (a, b; c, d)",
            "f(x) = \\begin{cases} 1 & \\text{맞으면} \\\\ 0 & \\text{그 외} \\end{cases}" to "f(x) = {1, 맞으면; 0, 그 외",
            "\\mathbb{R}^n \\not= \\mathcal{L}, \\alpha \\le \\beta" to "ℝⁿ ≠ ℒ, α ≤ β",
            "\\left\\{ x \\,\\middle|\\, x > 5 \\right\\}" to "{x | x > 5}",
            "f'(x) \\cdot 1,000.5 \\%" to "f′(x) ⋅ 1,000.5%",
            "{a \\over b} \\xrightarrow{\\text{열}} \\boxed{\\textcolor{red}{c}}" to "a/b ⟶(열) c",
            "\\operatorname{softmax}(z)_i" to "softmax(z)ᵢ",
            "\\ce{2H2 + O2 -> 2H2O}" to "2H₂ + O₂ → 2H₂O",
        ).forEach { (tex, want) -> assertThat(linear(tex)).isEqualTo(want) }
    }

    @Test
    fun `what is broken or not known is shown and never throws`() {
        assertThat(linear("\\foo{x} + 1")).isEqualTo("\\foox + 1")
        listOf("", "}", "{", "\\", "^", "_", "x^", "\\frac", "\\frac{1}", "\\sqrt[", "\\left(", "\\right)", "\\begin{pmatrix} a & ", "\\end{x}", "&", "\\\\", "a \\\\ ", "\\text{", "\\begin", "\\color{red}", "\\not", "x''^2_3^4", "\\hline", "\\begin{array}{", "\\overset{a}", "\\big", "\\limits", "{".repeat(3_900), "\\sqrt{".repeat(600), "\\frac".repeat(300), "\uD835").forEach { tex ->
            assertWithMessage(tex.take(20)).that(display(tex).width).isAtLeast(0f)
            linear(tex)
            MathTex.isFlat(MathTex.parse(tex))
        }
    }

    @Test
    fun `a fraction stands on the axis, its line between its halves`() {
        val (signs, lines) = drawn("\\frac{a}{b}")
        val rule = lines.single()
        assertThat(rule[1]).isEqualTo(rule[3])
        assertThat(rule[1]).isLessThan(0f)
        val (a, b) = signs
        assertThat(a.third + 20 * 0.2f).isLessThan(rule[1])
        assertThat(b.third - 20 * 0.7f).isGreaterThan(rule[1])
        assertThat(a.second).isEqualTo(b.second)
    }

    @Test
    fun `scripts are up and down and never touch, a sum's limits are over and under it`() {
        val (x, two, i) = drawn("x_i^2").first.sortedBy { listOf("x", "2", "i").indexOf(it.first) }
        assertThat(two.third).isLessThan(x.third)
        assertThat(i.third).isGreaterThan(x.third)
        assertThat(two.third + 20 * 0.72f * 0.2f).isLessThan(i.third - 20 * 0.72f * 0.7f)
        val sum = drawn("\\sum_{i}^{n}").first.associate { it.first to it.third }
        assertThat(sum["n"]!!).isLessThan(-20f)
        assertThat(sum["i"]!!).isGreaterThan(20f)
    }

    @Test
    fun `brackets grow with what they hold, and only then are drawn`() {
        assertThat(drawn("\\left( x \\right)").first.map { it.first }).containsExactly("(", "x", ")").inOrder()
        val (signs, lines) = drawn("\\left( \\frac{a}{b} \\right)")
        assertThat(signs.map { it.first }).containsExactly("a", "b")
        assertThat(lines).hasSize(3)
        assertThat(display("\\begin{pmatrix} a \\\\ b \\\\ c \\end{pmatrix}").height).isGreaterThan(60f)
    }

    @Test
    fun `room goes where a sign relates two things, not where it belongs to one`() {
        fun gaps(tex: String) = MathLayout.gaps(MathTex.parts(MathTex.parse(tex))).map { it > 0.2f }
        assertThat(gaps("a+b")).containsExactly(false, true, true).inOrder()
        assertThat(gaps("-b")).containsExactly(false, false).inOrder()
        assertThat(gaps("a=-b")).containsExactly(false, true, true, false).inOrder()
        assertThat(gaps("(-1)")).doesNotContain(true)
    }

    @Test
    fun `the columns of lines that belong together stand under each other`() {
        val signs = drawn("\\begin{aligned} aaa &= b \\\\ a &= ccc \\end{aligned}").first.filter { it.first == "=" }
        assertThat(signs).hasSize(2)
        assertThat(signs[0].second).isEqualTo(signs[1].second)
        assertThat(signs[0].third).isLessThan(signs[1].third)
        // Three letters of half a size, then room before the sign.
        assertThat(signs[0].second).isGreaterThan(3 * 10f + 4f)
    }
}
