package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

/** A sent message with links shows the links, not the pages the server read for the bot. All made up; there is no server. */
class SentLinksTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aMessageReadBackFromTheServerShowsItsLinksOnly() {
        val kept = "이 두 개 비교해 줘\n@url:`https://example.com/docs/guide/skills/optional/page-one`\n@url:`https://github.com/someone/some-workflow/blob/master/README.en.md`\n\n" +
            "--- Attached Context ---\n\n🌐 @url:`https://example.com/docs/guide/skills/optional/page-one` (3897 tokens)\n# A page\n아주 긴 본문"
        val chats = MadeUpChats(MadeUpChats.OPEN.copy(history = listOf(HistoryRow(HistoryRole.USER, FileRefs.shown(kept)), HistoryRow(HistoryRole.ASSISTANT, "비교해 볼게.")))).apply { pane = Pane.CHAT }
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        compose.onNodeWithText("github.com/…/README.en.md", substring = true).assertIsDisplayed()
        listOf("Attached Context", "아주 긴 본문", "@url").forEach { compose.onNodeWithText(it, substring = true).assertDoesNotExist() }
    }
}
