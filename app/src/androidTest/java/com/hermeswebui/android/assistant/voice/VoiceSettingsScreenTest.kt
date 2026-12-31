package com.hermeswebui.android.assistant.voice

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Dp
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

class VoiceSettingsScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<VoiceSettingsActivity>()

    private fun size(label: String): Pair<Dp, Dp> = compose.onNodeWithText(label).getUnclippedBoundsInRoot().let { (it.right - it.left) to (it.bottom - it.top) }

    /** The last one used to be what was left of the line: a thin bar without a word. */
    @Test
    fun everySpeedIsAsEasyToPickAsTheFirst() {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("0.70x"))
        val (width, height) = size("0.70x")
        val (lastWidth, lastHeight) = size("1.50x")
        assertThat((lastWidth - width).value).isWithin(4f).of(0f)
        assertThat((lastHeight - height).value).isWithin(1f).of(0f)
    }
}
