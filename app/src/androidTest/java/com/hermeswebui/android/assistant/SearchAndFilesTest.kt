package com.hermeswebui.android.assistant

import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.junit.Rule
import org.junit.Test

/** Words looked for in every chat, files that go with a question and answers that go to another app. All made up. */
class SearchAndFilesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun show(chats: MadeUpChats): MadeUpChats {
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        return chats
    }

    private fun old(id: String, title: String, profile: String = "nova") = ChatRow(id, title, "어제 빨래를 널었다", 1_600_000_000.0, profile = profile, defaultProfile = false)
    private fun look(chats: MadeUpChats, needle: String) {
        compose.onNode(hasSetTextAction()).performTextInput(needle)
        compose.waitUntil(5_000) { chats.found.needle == needle }
        compose.waitForIdle()
    }

    @Test
    fun aChatTheListHasNoLongerIsFoundAndOpened() {
        val chats = show(MadeUpChats().apply {
            peek = false
            // One of them is in the list as well: it is shown once.
            find = { ChatsFound(it, listOf(old("gone", "옛날 살림"), old("c1", "가짜 대화 1"))) }
        })
        compose.onNodeWithContentDescription(text(R.string.chat_action_search)).performClick()
        // One letter is asked of nobody.
        compose.onNode(hasSetTextAction()).performTextInput("빨")
        compose.onNodeWithText(text(R.string.chat_search_empty)).assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextClearance()
        look(chats, "빨래")
        compose.onNodeWithText(text(R.string.chat_found_title)).assertIsDisplayed()
        compose.onNodeWithText("가짜 대화 1").assertIsDisplayed()
        compose.onNodeWithText("옛날 살림").performClick()
        compose.waitForIdle()
        assertThat(chats.pane).isEqualTo(Pane.CHAT)
        assertThat(chats.saved).contains("find 빨래 in *")
    }

    @Test
    fun aSearchSaysThatItIsStillLookingAndThatItCouldNot() {
        val chats = show(MadeUpChats().apply { peek = false; find = { ChatsFound(it, asking = true) } })
        compose.onNodeWithContentDescription(text(R.string.chat_action_search)).performClick()
        look(chats, "가짜 대화 5")
        // What the phone knows itself is there at once.
        compose.onNodeWithText("가짜 대화 50").assertExists()
        compose.onNode(hasSetTextAction()).performTextClearance()
        look(chats, "없는 말")
        compose.onNodeWithText(text(R.string.chat_found_asking)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.chat_search_empty)).assertDoesNotExist()
        compose.runOnIdle { chats.found = chats.found.copy(asking = false, failed = true) }
        compose.onNodeWithText(text(R.string.chat_found_failed)).assertIsDisplayed()
        chats.find = { ChatsFound(it) }
        compose.onNodeWithText(text(R.string.assistant_action_retry_short)).performClick()
        compose.onNodeWithText(text(R.string.chat_search_empty)).assertIsDisplayed()
    }

    @Test
    fun filesGoWithAQuestionAndAreToldApartByTheirNames() {
        val chats = show(MadeUpChats(photos = listOf("p1", "보고서.pdf", "계약서.pdf")).apply { pane = Pane.CHAT })
        compose.onNodeWithText("보고서.pdf").assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.assistant_file_remove_cd, "계약서.pdf")).performScrollTo().performClick()
        compose.onNodeWithContentDescription(text(R.string.assistant_input_attach_cd)).performClick()
        compose.onNodeWithText(text(R.string.assistant_attach_limit)).assertIsDisplayed()
        listOf(R.string.assistant_photo_pick, R.string.assistant_photo_take).forEach { compose.onNodeWithText(text(it)).assertIsDisplayed() }
        compose.onNodeWithText(text(R.string.assistant_file_pick)).performClick()
        compose.waitForIdle()
        assertThat(chats.saved).containsExactly("without 계약서.pdf", "pick files").inOrder()
        // The tray is done with.
        compose.onNodeWithText(text(R.string.assistant_file_pick)).assertDoesNotExist()
    }

    @Test
    fun anAnswerIsHandedToAnotherAppWithoutItsMarks() {
        show(MadeUpChats(MadeUpChats.OPEN.copy(history = listOf(HistoryRow(HistoryRole.USER, "질문"), HistoryRow(HistoryRole.ASSISTANT, "**답**이에요")))).apply { pane = Pane.CHAT })
        val phone = InstrumentationRegistry.getInstrumentation()
        var handed: Intent? = null
        // Android's own sheet stays closed; what would be in it is enough.
        val sheet = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
                if (intent.action == Intent.ACTION_CHOOSER) Instrumentation.ActivityResult(0, null).also { handed = intent } else null
        }
        phone.addMonitor(sheet)
        try {
            // The question has no such button.
            val share = compose.onAllNodesWithContentDescription(text(R.string.assistant_share))
            assertThat(share.fetchSemanticsNodes()).hasSize(1)
            share[0].performClick()
            compose.waitForIdle()
        } finally {
            phone.removeMonitor(sheet)
        }
        @Suppress("DEPRECATION") val inside = handed?.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertThat(inside?.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(inside?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("답이에요")
    }
}
