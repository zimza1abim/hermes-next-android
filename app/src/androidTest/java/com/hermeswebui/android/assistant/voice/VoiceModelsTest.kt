package com.hermeswebui.android.assistant.voice

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Every model a call can run on is there to pick, all of it on the screen, and the picked one is kept. No key and no call. */
class VoiceModelsTest {
    @get:Rule
    val compose = createAndroidComposeRule<VoiceSettingsActivity>()

    private lateinit var before: VoiceSettings
    private val store get() = VoiceSettingsStore(compose.activity)

    @Before
    fun keep() { before = store.load() }

    @After
    fun putBack() = store.save(before)

    @Test
    fun everyModelCanBePicked() {
        val width = compose.onRoot().fetchSemanticsNode().size.width
        LiveModel.entries.forEach { model ->
            val chip = compose.onNodeWithText(model.label).assertIsDisplayed()
            assertThat(chip.fetchSemanticsNode().boundsInRoot.right).isAtMost(width.toFloat())
            chip.performClick()
            compose.waitForIdle()
            assertThat(store.load().model).isEqualTo(model)
        }
    }
}
