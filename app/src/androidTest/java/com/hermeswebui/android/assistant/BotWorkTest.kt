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

    private fun working(vararg steps: WorkStep, said: String = "구조부터 보고 답할게.") {
        // Its dots never rest, so the clock is moved by hand.
        compose.mainClock.autoAdvance = false
        show(asked.copy(segments = if (said.isEmpty()) emptyMap() else mapOf(0 to said), work = BotWork(steps.toList())))
        compose.mainClock.advanceTimeBy(1_500)
    }

    @Test
    fun anAnswerThatWaitsForAToolSaysSo() {
        working(ToolUse("0", "read_file", running = false), ToolUse("1", "terminal", "grep -r blush ."))
        // Beside the text and under the name.
        assertThat(compose.onAllNodesWithText(text(R.string.tool_command)).fetchSemanticsNodes()).hasSize(2)
        compose.onNodeWithText("grep -r blush .").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.work_so_far, text(R.string.tool_read_done) + " 1")).assertIsDisplayed()
    }

    @Test
    fun aThoughtIsSaidInItsOwnWordsAlsoBeforeTheFirstWordOfTheAnswer() {
        working(Thought("먼저 본다. 생성기가 CSS를 어디에 넣는지 찾아야 한다", open = true), said = "")
        compose.onNodeWithText("생성기가 CSS를 어디에 넣는지 찾아야 한다").assertIsDisplayed()
    }

    @Test
    fun anAnswerThatPausesWithoutAWordOfWhyDoesNotLookFrozen() {
        working()
        compose.onNodeWithText(text(R.string.assistant_thinking)).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithText(text(R.string.assistant_thinking)).assertIsDisplayed()
    }

    @Test
    fun aFinishedAnswerTellsWhatWasDoneForIt() {
        show(asked.copy(status = TurnStatus.DONE, final = "가능해.", answeredAt = 1_800_000_000_000, work = BotWork(listOf(
            Thought("생성기를 봐야겠다", open = false), ToolUse("1", "terminal", "grep -r blush .", running = false, took = 1.4), ToolUse("2", "read_file", "generator.ts", running = false),
        ))))
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.work_count, 2)).performClick()
        compose.waitForIdle()
        listOf("생성기를 봐야겠다", "grep -r blush .", "generator.ts").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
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
