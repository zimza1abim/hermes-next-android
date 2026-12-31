package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import com.hermeswebui.android.webapp.GatewayEvent
import com.hermeswebui.android.webapp.RpcId
import org.junit.Rule
import org.junit.Test

/** What matters can be read and reached, however long it is and however it is read. All made up; there is no server. */
class EverythingInReachTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int) = compose.activity.getString(id)

    private fun show(chats: MadeUpChats): MadeUpChats {
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        return chats
    }

    @Test
    fun allOfACommandCanBeReadBeforeItIsAllowed() {
        val command = (1..30).joinToString("\n") { "echo 줄 $it" } + "\nrm -rf build"
        val request = GatewayEvent.ApprovalRequested("s", RpcId.fromToken("\"r1\"")!!, "r1", command, "빌드 폴더를 정리해요", "terminal", emptyList())
        show(MadeUpChats(MadeUpChats.OPEN.copy(runtimeId = "s", requests = listOf(request))).apply { pane = Pane.CHAT })
        // The chat goes to its end first, where the card is.
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("빌드 폴더를 정리해요").assertIsDisplayed() }.isSuccess }
        compose.onNodeWithText(text(R.string.approval_more_below)).assertIsDisplayed()
        repeat(4) { compose.onNodeWithText("rm -rf build", substring = true).performTouchInput { swipeUp() } }
        compose.waitForIdle()
        // At its end nothing is left to be read.
        compose.onNodeWithText(text(R.string.approval_more_below)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.assistant_approval_allow_once)).assertIsDisplayed()
    }

    @Test
    fun anAnswerReadBackFromTheServerCanBeCopiedToo() {
        show(MadeUpChats(MadeUpChats.OPEN.copy(history = listOf(HistoryRow(HistoryRole.USER, "질문"), HistoryRow(HistoryRole.ASSISTANT, "답")))).apply { pane = Pane.CHAT })
        assertThat(compose.onAllNodesWithContentDescription(text(R.string.assistant_copy)).fetchSemanticsNodes()).hasSize(1)
    }

    @Test
    fun theLastOfFourPhotosCanBeTakenOutAgain() {
        val chats = show(MadeUpChats(photos = listOf("p1", "p2", "p3", "p4")).apply { pane = Pane.CHAT })
        val remove = compose.onAllNodesWithContentDescription(text(R.string.assistant_photo_remove_cd))
        remove[3].performScrollTo().performClick()
        compose.waitForIdle()
        assertThat(chats.saved).containsExactly("without p4")
    }

    @Test
    fun besideTheListAScreenReaderGetsTheWayBackToTheChatAndNotEverythingInIt() {
        val chats = show(MadeUpChats().apply { pane = Pane.CHAT })
        compose.onNodeWithText("가짜 메시지 11", substring = true).assertExists()
        chats.pane = Pane.LIST
        compose.waitForIdle()
        compose.onNodeWithText("가짜 메시지 11", substring = true).assertDoesNotExist()
        assertThat(compose.onAllNodesWithContentDescription(compose.activity.getString(R.string.chat_resume_cd, "열린 대화")).fetchSemanticsNodes()).hasSize(1)
    }

    @Test
    fun whereAnAnswerIsWrittenOrUnreadIsAlsoSaid() {
        show(MadeUpChats(news = true))
        listOf(R.string.chat_state_running, R.string.chat_state_unread).forEach { state ->
            assertThat(compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(state))).fetchSemanticsNodes()).isNotEmpty()
        }
    }
}
