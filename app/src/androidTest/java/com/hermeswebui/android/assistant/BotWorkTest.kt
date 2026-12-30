package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.junit.Rule
import org.junit.Test

/** A chat says what its bot is doing while nothing is written, and hands over the files the bot made. All made up; there is no server. */
class BotWorkTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int) = compose.activity.getString(id)

    private fun show(turn: AssistantTurn): MadeUpChats {
        val chats = MadeUpChats(MadeUpChats.OPEN.copy(history = emptyList(), turns = listOf(turn))).apply { pane = Pane.CHAT }
        compose.setContent { chats.Screen() }
        return chats
    }

    private val asked = AssistantTurn("t", AssistantMode.ASK, "가능해?", "가능해?", TurnStatus.STREAMING)

    @Test
    fun anAnswerThatWaitsForAToolSaysSo() {
        compose.mainClock.autoAdvance = false
        show(asked.copy(segments = mapOf(0 to "구조부터 보고 답할게."), tools = listOf(ToolUse("1", "terminal", "grep -r blush ."))))
        compose.mainClock.advanceTimeBy(1_500)
        // Beside the text and under the name.
        assertThat(compose.onAllNodesWithText(text(R.string.tool_command)).fetchSemanticsNodes()).hasSize(2)
        compose.onNodeWithText("grep -r blush .", substring = true).assertIsDisplayed()
    }

    @Test
    fun anAnswerThatPausesWithoutAToolDoesNotLookFrozen() {
        compose.mainClock.autoAdvance = false
        show(asked.copy(segments = mapOf(0 to "구조부터 보고 답할게.")))
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText(text(R.string.assistant_thinking)).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithText(text(R.string.assistant_thinking)).assertIsDisplayed()
    }

    @Test
    fun aFileOfAnyKindIsACardThatDownloadsIt() {
        val chats = show(asked.copy(status = TurnStatus.DONE, final = "전체 파일이야.\n\nMEDIA:/Users/x/work/userstyle.full.css\nMEDIA:/Users/x/work/backup.7z"))
        compose.waitForIdle()
        compose.onNodeWithText("MEDIA", substring = true).assertDoesNotExist()
        compose.onNodeWithText("backup.7z").assertIsDisplayed()
        compose.onNodeWithText("userstyle.full.css").performClick()
        compose.waitForIdle()
        assertThat(chats.saved).containsExactly("/Users/x/work/userstyle.full.css")
        compose.onNodeWithText(MadeUpChats.SAVING).assertIsDisplayed()
    }
}
