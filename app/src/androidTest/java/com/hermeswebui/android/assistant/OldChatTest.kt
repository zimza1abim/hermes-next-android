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
        // As the server keeps it, so that all of the way from there to the screen is gone.
        val kept = AssistantProtocol.parse(
            """{"jsonrpc":"2.0","id":1,"result":{"session_id":"s","messages":[{"role":"user","text":"빌드해 줘"},
            {"role":"user","text":"[IMPORTANT: Background process p1 finished]","display_kind":"process_complete","display_metadata":{"display_text":"build finished"}},
            {"role":"user","text":"[Background process p1 heartbeat #1 after 60s]"},
            {"role":"tool","name":"terminal","context":"make","tool_call_id":"1"},{"role":"assistant","text":"- [x] *빌드*가 끝났어"}]}}""",
        ) as AssistantFrame.Reply
        val rows = kept.history!!
        val chats = MadeUpChats(MadeUpChats.OPEN.copy(history = rows)).apply { pane = Pane.CHAT }
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.notice_process)).assertIsDisplayed()
        compose.onNodeWithText("build finished").assertIsDisplayed()
        compose.onNodeWithText("heartbeat", substring = true).assertDoesNotExist()
        compose.onNodeWithText("빌드가 끝났어").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.work_count, 1)).assertIsDisplayed()
    }
}
