package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt
import org.junit.Test

/** Everything in the app moves by [Motion]. */
class MotionTest {
    private val res = File("src/main/res")
    private val sources = File("src/main/java/com/hermeswebui/android")

    /** How much of the way a critically damped spring has gone after [t] seconds. */
    private fun gone(stiffness: Float, t: Float): Float = sqrt(stiffness).let { w -> 1 - (1 + w * t) * exp(-w * t) }

    @Test
    fun `what travels never swings past its place`() {
        assertThat(Motion.glide<Float>().dampingRatio).isEqualTo(1f)
        assertThat(Motion.quick<Float>().dampingRatio).isEqualTo(1f)
        assertThat(gone(Motion.glide<Float>().stiffness, Motion.GLIDE_MS / 1_000f)).isGreaterThan(0.99f)
    }

    /** Android draws the way between two screens from a curve; the pages inside a screen follow the spring. */
    @Test
    fun `screens and pages follow the same curve`() {
        val (x1, y1, x2, y2) = Regex("""control[XY][12]="([\d.]+)"""").findAll(File(res, "anim/glide.xml").readText()).map { it.groupValues[1].toFloat() }.toList()
        fun bezier(a: Float, b: Float, s: Float) = 3 * (1 - s) * (1 - s) * s * a + 3 * (1 - s) * s * s * b + s * s * s
        fun curve(x: Float): Float {
            var low = 0f
            var high = 1f
            repeat(30) { ((low + high) / 2).let { if (bezier(x1, x2, it) < x) low = it else high = it } }
            return bezier(y1, y2, low)
        }
        mapOf("page_in" to Motion.glide<Float>(), "page_aside" to Motion.glide(), "page_return" to Motion.glide(), "page_out" to Motion.glide(), "dialog_in" to Motion.quick(), "dialog_out" to Motion.quick(), "fade_in" to Motion.quick(), "fade_out" to Motion.quick()).forEach { (name, spring) ->
            val seconds = Regex("""android:duration="(\d+)"""").findAll(File(res, "anim/$name.xml").readText()).single().groupValues[1].toFloat() / 1_000
            for (i in 0..20) assertWithMessage("$name at $i/20").that(abs(curve(i / 20f) - gone(spring.stiffness, seconds * i / 20))).isLessThan(0.03f)
        }
        listOf("page_aside", "page_return").forEach { name ->
            val text = File(res, "anim/$name.xml").readText()
            assertThat(text).contains("\"-${(Motion.ASIDE * 100).toInt()}%p\"")
            assertThat(text).contains("Alpha=\"${Motion.DIMMED}\"")
        }
    }

    @Test
    fun `every window has the app's motion`() {
        val themes = Regex("""<style name="(Theme\.\w+)".*?</style>""", RegexOption.DOT_MATCHES_ALL).findAll(File(res, "values/themes.xml").readText()).toList()
        assertThat(themes).hasSize(4)
        themes.forEach { assertWithMessage(it.groupValues[1]).that(it.value).contains("windowAnimationStyle\">@style/Motion.Hermes") }
    }

    /** A list's way is asked for anew with each frame; a frame that comes late must not change where it is. */
    @Test
    fun `a list slows down into its place at any frame rate`() {
        fun ride(frames: List<Float>): List<Float> {
            var left = 4_000f
            var before = 0f
            return frames.map { now -> left = glideLeft(left, before, now); before = now; left }
        }
        val fast = ride(List(120) { (it + 1) / 120f })
        val slow = ride(List(60) { (it + 1) / 60f })
        val broken = ride(listOf(1 / 60f, 2 / 60f, 0.25f, 0.5f, 1f))
        assertThat(fast.last()).isLessThan(1f)
        assertThat(fast.zipWithNext().all { (a, b) -> b in 0f..a }).isTrue()
        slow.forEachIndexed { i, left -> assertThat(left).isWithin(1f).of(fast[2 * i + 1]) }
        assertThat(broken[2]).isWithin(1f).of(fast[29])
        assertThat(broken[3]).isWithin(1f).of(fast[59])
        // The first frame is a beginning, not a jump, and none after it is one either.
        assertThat((listOf(4_000f) + slow).zipWithNext { a, b -> a - b }.max()).isLessThan(4_000f * 0.1f)
    }

    /** A page takes longer to build than a frame, just when it sets off; it must not turn up in the middle of its way. */
    @Test
    fun `a late frame holds a movement up and does not skip it`() {
        val ms = 1_000_000L
        fun steps(vararg waits: Long): List<Long> {
            val time = SteadyTime()
            var now = 5_000_000 * ms
            time.at(now)
            repeat(40) { now += 8 * ms; time.at(now) }
            var before = time.at(now)
            return waits.map { wait -> now += wait * ms; time.at(now).let { shown -> (shown - before).also { before = shown } / ms } }
        }
        assertThat(steps(8, 160, 8, 8)).containsExactly(8L, 25L, 8L, 8L).inOrder()
        assertThat(steps(8, 8, 16, 16)).containsExactly(8L, 8L, 16L, 16L).inOrder()
        // A few late ones after each other are still held up, but a phone that is always late only for a quarter of a second.
        assertThat(steps(8, 160, 90, 60, 8)).containsExactly(8L, 25L, 25L, 25L, 8L).inOrder()
        assertThat(steps(*LongArray(20) { 70 }).sum()).isEqualTo(1_400L - 250)
        assertThat(steps(200, 200, *LongArray(32) { 8 }, 200).last()).isEqualTo(25L)
        val time = SteadyTime()
        assertThat(time.at(77)).isEqualTo(time.at(77))
    }

    @Test
    fun `the app starts with the steady time`() {
        assertThat(File("src/main/AndroidManifest.xml").readText()).contains("android:name=\".HermesApplication\"")
        assertThat(File(sources, "HermesApplication.kt").readText()).contains("SteadyFrames.install()")
    }

    /** A timing written into a screen is how things came to move each in their own way. */
    @Test
    fun `no screen has a timing of its own`() {
        // What the call says in words, light and spinners follows the voice, not the screen.
        val own = setOf("Motion.kt", "MaterialMotion.kt", "AuraParams.kt")
        val words = Regex("""\b(appear|tint|cutP)\.animateTo""")
        val loops = Regex("""infiniteRepeatable\((?:[^()]|\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\))*\)""")
        val timing = Regex("""\b(tween|spring|keyframes)\(|\b(fadeIn|fadeOut|expandVertically|shrinkVertically|scaleIn|scaleOut)\(\)|\bslide(In|Out)(Horizontally|Vertically) \{|animateScrollTo(Page|Item)\(|\.animateItem\(\)|overridePendingTransition\(android""")
        val bare = Regex("""animate(Float|Color|Dp)AsState\((?!.*(Motion|glide))[^\n]*""")
        val found = sources.walk().filter { it.extension == "kt" && it.name !in own }.flatMap { file ->
            loops.replace(file.readText(), "").lines().filter { line -> !line.startsWith("import ") && !words.containsMatchIn(line) && timing.containsMatchIn(line) || bare.containsMatchIn(line) && "\n" !in line && line.trimEnd().endsWith(")") }
                .map { "${file.name}: ${it.trim()}" }
        }.toList()
        assertThat(found).isEmpty()
    }
}
