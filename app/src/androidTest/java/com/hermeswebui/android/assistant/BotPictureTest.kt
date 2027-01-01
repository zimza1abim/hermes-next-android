package com.hermeswebui.android.assistant

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

/** A picture picked for a bot: its middle, small, and on white where it was see-through. */
class BotPictureTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun avatar(width: Int, height: Int, draw: Canvas.() -> Unit): Bitmap {
        val file = File(context.cacheDir, "made-up-picture.png")
        try {
            val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { Canvas(this).draw() }
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return Base64.decode(AssistantImages.avatar(context, Uri.fromFile(file)), Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        } finally {
            file.delete()
        }
    }

    private fun near(color: Int, other: Int) = listOf(Color.red(color) - Color.red(other), Color.green(color) - Color.green(other), Color.blue(color) - Color.blue(other)).all { it in -12..12 }

    @Test
    fun theMiddleIsTakenAndMadeSmall() {
        // Red to the left and right of a blue square: none of the red may be in it.
        val made = avatar(1_800, 900) {
            drawColor(Color.RED)
            drawRect(450f, 0f, 1_350f, 900f, Paint().apply { color = Color.BLUE })
        }
        assertThat(made.width).isEqualTo(made.height)
        assertThat(made.width).isLessThan(900)
        listOf(4 to 4, made.width / 2 to made.height / 2, made.width - 5 to made.height - 5).forEach { (x, y) -> assertThat(near(made.getPixel(x, y), Color.BLUE)).isTrue() }
    }

    @Test
    fun aSmallSeeThroughPictureKeepsItsSizeAndIsWhiteThere() {
        val made = avatar(60, 60) { drawRect(0f, 0f, 30f, 60f, Paint().apply { color = Color.BLACK }) }
        assertThat(made.width).isEqualTo(60)
        assertThat(near(made.getPixel(8, 30), Color.BLACK)).isTrue()
        assertThat(near(made.getPixel(52, 30), Color.WHITE)).isTrue()
    }
}
