package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.junit.Rule
import org.junit.Test

/** The conversation as a card over the list: pushed to the right it uncovers the list and stays partly in sight there. */
class DeckTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val chats = MadeUpChats()

    private fun show(pane: Pane) {
        chats.pane = pane
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
    }

    private val width get() = compose.onRoot().fetchSemanticsNode().size.width.toFloat()
    private fun card() = compose.onNodeWithContentDescription(compose.activity.getString(R.string.chat_resume_cd, "열린 대화"))
    private fun button(label: Int) = compose.onNodeWithContentDescription(compose.activity.getString(label)).fetchSemanticsNode().boundsInRoot

    @Test
    fun aPushToTheRightUncoversTheListAndOneToTheLeftDoesNot() {
        show(Pane.CHAT)
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertThat(chats.pane).isEqualTo(Pane.CHAT)
        compose.onRoot().performTouchInput { swipeRight(startX = centerX) }
        compose.waitForIdle()
        assertThat(chats.pane).isEqualTo(Pane.LIST)
    }

    @Test
    fun aQuarterOfTheConversationStaysAtTheRightAndTheListFitsBesideIt() {
        show(Pane.LIST)
        val least = with(compose.density) { LIST_LEAST.toPx() }
        val peek = peekOf(width, least)
        assertThat(card().fetchSemanticsNode().boundsInRoot.left).isWithin(2f).of(width - peek)
        // Everything the list offers is beside the card and not under it, whole and apart.
        val footer = listOf(R.string.dock_chats, R.string.dock_discover, R.string.menu_cron_title, R.string.chat_action_voice_start).map(::button)
        val head = listOf(R.string.chat_action_search, R.string.chat_action_add, R.string.menu_title).map(::button)
        assertThat(compose.onNodeWithContentDescription(APP_MARK).fetchSemanticsNode().boundsInRoot.right).isAtMost(head.first().left)
        listOf(footer, head).forEach { row ->
            assertThat(row.first().left).isAtLeast(0f)
            row.zipWithNext { a, b -> assertThat(b.left).isAtLeast(a.right - 1f) }
            assertThat(row.last().right).isAtMost(width - peek)
        }
    }

    @Test
    fun theConversationComesBackWithAPullToTheLeftAndWithATap() {
        show(Pane.LIST)
        compose.onRoot().performTouchInput { swipe(centerRight.copy(x = right - 20f), centerRight.copy(x = right * 0.2f), 200) }
        compose.waitForIdle()
        assertThat(chats.pane).isEqualTo(Pane.CHAT)
        compose.runOnUiThread { chats.pane = Pane.LIST }
        compose.waitForIdle()
        card().performClick()
        compose.waitForIdle()
        assertThat(chats.pane).isEqualTo(Pane.CHAT)
        // Back in its place it has the whole width, and nothing of the list can be reached.
        assertThat(compose.onAllNodesWithText("가짜 대화 0").fetchSemanticsNodes()).isEmpty()
    }

    @Test
    fun aNewChatAndANewGroupAreBothUnderThePlus() {
        show(Pane.LIST)
        val add = compose.onNodeWithContentDescription(compose.activity.getString(R.string.chat_action_add))
        add.performClick()
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.chat_action_new)).performClick()
        compose.waitForIdle()
        assertThat(chats.begun).isEqualTo(1)
        add.performClick()
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.chat_new_group_short)).performClick()
        compose.waitForIdle()
        // No group can be made with these: it says so instead of showing nothing to pick.
        compose.onNodeWithText(compose.activity.getString(R.string.chat_new_group_cannot)).assertExists()
    }
}
