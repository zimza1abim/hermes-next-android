package com.hermeswebui.android.assistant

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

/** Choosing what of a picture becomes a bot's face: with two fingers, one, the buttons and a tap twice. */
class PictureCropPageTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aPictureIsMadeLargerMovedAndTaken() {
        val taken = mutableListOf<Crop>()
        val picture = Bitmap.createBitmap(1_200, 600, Bitmap.Config.ARGB_8888)
        compose.setContent { HermesTheme { PictureCropPage(picture, {}) { taken += it } } }
        val view = compose.onNodeWithContentDescription("동그라미 안에", substring = true)
        val done = compose.onNodeWithText("이대로 쓰기").assertIsDisplayed()
        done.performClick()
        assertThat(taken.last()).isEqualTo(Crop(1_200, 600))
        view.performTouchInput { pinch(center + Offset(-40f, 0f), center + Offset(-200f, 0f), center + Offset(40f, 0f), center + Offset(200f, 0f)) }
        done.performClick()
        val near = taken.last()
        assertThat(near.zoom).isGreaterThan(2f)
        view.performTouchInput { swipe(center, center + Offset(-200f, 0f)) }
        done.performClick()
        assertThat(taken.last().x).isGreaterThan(near.x)
        view.performTouchInput { doubleClick() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("작게").performClick()
        done.performClick()
        assertThat(taken.last().zoom).isWithin(0.01f).of(0.8f)
    }
}
