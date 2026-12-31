package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.hermeswebui.android.R
import org.junit.Rule
import org.junit.Test

/** A chat read back from the server: who said what, what Hermes noted, and what was done. All made up; there is no server. */
class OldChatTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun whatHermesNotedAndWhatWasDoneShowInAnOldChat() {
        val rows = listOf(
            HistoryRow(HistoryRole.USER, "빌드해 줘"), HistoryRow(HistoryRole.NOTICE, "build finished", kind = "process_complete"),
            HistoryRow(HistoryRole.ASSISTANT, "- [x] *빌드*가 끝났어", work = BotWork(listOf(ToolUse("1", "terminal", "make", running = false)))),
        )
        val chats = MadeUpChats(MadeUpChats.OPEN.copy(history = rows)).apply { pane = Pane.CHAT }
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.notice_process)).assertIsDisplayed()
        compose.onNodeWithText("빌드가 끝났어").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.work_count, 1)).assertIsDisplayed()
    }
}
