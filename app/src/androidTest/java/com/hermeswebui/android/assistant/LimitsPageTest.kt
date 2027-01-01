package com.hermeswebui.android.assistant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import java.time.Instant
import org.junit.Rule
import org.junit.Test

/** What a bot has left, the models that take over, and what goes with a message to a group. */
class LimitsPageTest {
    @get:Rule val compose = createComposeRule()

    @org.junit.Before
    fun nothingWasToldYet() { LimitTold.forget(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext) }

    private val own = AssistantModel("codex", "gpt-a")
    private val other = AssistantModel("gemini", "flash-b")
    private val third = AssistantModel("gemini", "pro-c")
    private fun limits(used: Double) = BotLimits("codex", listOf(
        ProviderLimit("codex", "ChatGPT", listOf(LimitWindow("5h", used, Instant.now().plusSeconds(5_000)))), ProviderLimit("gemini", "Gemini", emptyList()),
    ), 1)

    @Test
    fun whatIsLeftAndTheSparesAreShownAndMoved() {
        val chats = MadeUpChats()
        chats.bot = BotView(profile = "nova", models = Catalog(listOf(CatalogProvider("codex", "ChatGPT", listOf(own)), CatalogProvider("gemini", "Gemini", listOf(other, third)))), spares = listOf(SpareModel.of(other)))
        chats.limits = mapOf("nova" to limits(70.0))
        compose.setContent { chats.Screen() }
        compose.runOnIdle { chats.pane = Pane.BOT_MODEL }
        compose.onNodeWithText("30% 남음", substring = true).assertIsDisplayed()
        compose.onNodeWithText("알려 주지 않아요").assertIsDisplayed()
        compose.onNodeWithText("예비 모델 추가").performClick()
        compose.waitForIdle()
        // The last of that name is the one in the sheet, over the page.
        compose.onAllNodesWithText("Gemini").run { get(fetchSemanticsNodes().size - 1) }.performClick()
        compose.waitForIdle()
        compose.onNodeWithText("pro-c").performClick()
        compose.waitForIdle()
        assertThat(chats.saved).contains("spares [flash-b, pro-c]")
        compose.onNodeWithText("2").performClick()
        compose.onNodeWithText("위로").performClick()
        compose.waitForIdle()
        assertThat(chats.saved.last()).isEqualTo("spares [pro-c, flash-b]")
    }

    @Test
    fun theModelsAreUnderTheirProviderOnceItIsTapped() {
        val chats = MadeUpChats()
        chats.bot = BotView(profile = "nova", models = Catalog(listOf(CatalogProvider("codex", "ChatGPT", listOf(own)), CatalogProvider("gemini", "Gemini", listOf(other, third)))))
        compose.setContent { chats.Screen() }
        compose.runOnIdle { chats.pane = Pane.BOT_MODEL }
        compose.waitForIdle()
        compose.onNodeWithText("ChatGPT").assertIsDisplayed()
        compose.onNodeWithText("2개", substring = true).assertExists()
        listOf(own, other, third).forEach { compose.onNodeWithText(it.model).assertDoesNotExist() }
        compose.onNodeWithText("Gemini").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("flash-b").assertIsDisplayed()
        compose.onNodeWithText("pro-c").assertIsDisplayed()
        compose.onNodeWithText(own.model).assertDoesNotExist()
        compose.onNodeWithText("Gemini").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("flash-b").assertDoesNotExist()
        // A search goes through all of them and shows what it finds at once.
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput(own.model)
        compose.waitForIdle()
        compose.onAllNodesWithText(own.model).fetchSemanticsNodes().let { assertThat(it.size).isAtLeast(2) }
        compose.onNodeWithText("Gemini").assertDoesNotExist()
    }

    @Test
    fun thatLittleIsLeftIsSaidOnceAndThatNothingIsOnceMore() {
        val chats = MadeUpChats()
        chats.limits = mapOf("main" to limits(50.0))
        compose.setContent { chats.Screen() }
        compose.runOnIdle { chats.peek = false; chats.pane = Pane.CHAT }
        compose.waitForIdle()
        fun notice() = compose.onNodeWithText("ChatGPT 한도", substring = true)
        fun used(percent: Double) { compose.runOnIdle { chats.limits = mapOf("main" to limits(percent)) }; compose.waitForIdle() }
        notice().assertDoesNotExist()
        used(94.0)
        compose.onNodeWithText("ChatGPT 한도 6% 남음", substring = true).assertIsDisplayed().performClick()
        compose.waitForIdle()
        notice().assertDoesNotExist()
        // Neither as it gets less, nor after the chat was left for a group or a page.
        used(96.0)
        notice().assertDoesNotExist()
        compose.runOnIdle { chats.pane = Pane.ROOM }; compose.waitForIdle()
        compose.runOnIdle { chats.pane = Pane.CHAT }; compose.waitForIdle()
        notice().assertDoesNotExist()
        used(100.0)
        compose.onNodeWithText("ChatGPT 한도를 다 썼어요", substring = true).assertIsDisplayed()
        // It goes by itself.
        compose.mainClock.advanceTimeBy(11_000)
        compose.waitForIdle()
        notice().assertDoesNotExist()
    }

    @Test
    fun aFileHoldsTheMessageToTheGroupUntilItIsThere() {
        val chats = MadeUpChats(group = RoomView(RoomRow("r", "회의", emptyList(), 1.0)))
        chats.uploads = listOf(RoomUpload("u1", "계획.pdf", null, 10))
        compose.setContent { chats.Screen() }
        compose.runOnIdle { chats.peek = false; chats.pane = Pane.ROOM }
        compose.waitForIdle()
        compose.onNodeWithText("올리는 중").assertIsDisplayed()
        compose.onNodeWithContentDescription("보내기").assertIsNotEnabled()
        compose.runOnIdle { chats.uploads = listOf(RoomUpload("u1", "계획.pdf", null, 10, manifest = "{}")) }
        compose.waitForIdle()
        compose.onNodeWithText("올리는 중").assertDoesNotExist()
        compose.onNodeWithContentDescription("보내기").assertIsEnabled()
        compose.onNodeWithContentDescription("계획.pdf 빼기").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("계획.pdf").assertDoesNotExist()
        compose.onNodeWithContentDescription("사진이나 파일 보내기").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("파일").performClick()
        compose.waitForIdle()
        assertThat(chats.saved).contains("pick files")
    }
}
