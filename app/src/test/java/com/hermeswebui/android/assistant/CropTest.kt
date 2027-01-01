package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CropTest {
    private val wide = Crop(1_000, 500)

    @Test
    fun `it begins with the largest square in the middle`() {
        assertThat(listOf(wide.side, wide.left, wide.top)).containsExactly(500f, 250f, 0f).inOrder()
    }

    @Test
    fun `no edge comes in while the picture is large enough`() {
        assertThat(wide.moved(9f, 9f).let { it.left to it.top }).isEqualTo(0f to 0f)
        assertThat(wide.moved(-9f, -9f).let { it.left + it.side to it.top + it.side }).isEqualTo(1_000f to 500f)
        val near = wide.zoomed(2f).moved(9f, 9f)
        assertThat(listOf(near.side, near.left, near.top)).containsExactly(250f, 0f, 0f).inOrder()
    }

    @Test
    fun `what is between the fingers stays there`() {
        val at = { crop: Crop -> crop.left + 0.25f * crop.side to crop.top + 0.75f * crop.side }
        val near = wide.zoomed(2f, 0.25f, 0.75f)
        assertThat(at(near).first).isWithin(0.01f).of(at(wide).first)
        assertThat(at(near).second).isWithin(0.01f).of(at(wide).second)
    }

    @Test
    fun `it goes as far as the whole picture in the circle, and no closer than can be seen`() {
        val far = wide.zoomed(0.001f)
        // The corners of the picture are inside the circle, or nearly.
        assertThat(far.side).isGreaterThan(1_000f)
        assertThat(far.x to far.y).isEqualTo(500f to 250f)
        assertThat(wide.zoomed(1_000f).zoom).isEqualTo(Crop.MOST)
        // Moved while it is all there, it stays in the middle.
        assertThat(far.moved(0.3f, 0.3f)).isEqualTo(far)
    }
}
