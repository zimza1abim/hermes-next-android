package com.hermeswebui.android.assistant.voice

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Every model a call can run on is there to pick, and the Korean voices with the model that has them. No key and no call. */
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

    @Test
    fun theKoreanVoicesComeWithTheirModelAndAPickedOneIsKept() {
        val list = compose.onNode(hasScrollToNodeAction())
        val group = compose.activity.getString(R.string.voice_settings_korean_voices, Voice.KOREAN.size)
        compose.onNodeWithText(LiveModel.GEMINI_3_8_LIVE.label).performClick()
        list.performScrollToNode(hasText(Voice.COMMON.last().label))
        compose.onNodeWithText(group).assertDoesNotExist()
        list.performScrollToNode(hasText(compose.activity.getString(R.string.voice_settings_korean_hint, Voice.KOREAN.size)))

        list.performScrollToNode(hasText(LiveModel.GEMINI_4_LIVE.label))
        compose.onNodeWithText(LiveModel.GEMINI_4_LIVE.label).performClick()
        list.performScrollToNode(hasText(group))
        listOf(Voice.KOREAN.first(), Voice.KOREAN.last(), Voice.COMMON.last()).forEach { voice ->
            list.performScrollToNode(hasText(voice.label))
            compose.onNodeWithText(voice.label).performClick()
            compose.waitForIdle()
            assertThat(store.load().voice).isEqualTo(voice)
        }
    }
}
