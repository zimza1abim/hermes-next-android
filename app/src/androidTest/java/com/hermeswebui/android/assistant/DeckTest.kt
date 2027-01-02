package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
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

    /** Nothing of the conversation is left at the side, and the list has its room. */
    private fun assertAway() {
        assertThat(chats.pane).isEqualTo(Pane.LIST)
        assertThat(chats.peek).isFalse()
        card().assertDoesNotExist()
        assertThat(button(R.string.menu_title).right).isGreaterThan(width - peekOf(width, with(compose.density) { LIST_LEAST.toPx() }))
    }

    private fun assertAside() {
        assertThat(chats.pane).isEqualTo(Pane.LIST)
        assertThat(chats.peek).isTrue()
        val peek = peekOf(width, with(compose.density) { LIST_LEAST.toPx() })
        assertThat(card().fetchSemanticsNode().boundsInRoot.left).isWithin(2f).of(width - peek)
        assertThat(button(R.string.menu_title).right).isAtMost(width - peek)
    }

    @Test
    fun theSamePushTwicePutsTheConversationAside_andThenAway() {
        show(Pane.CHAT)
        // However far the finger goes, one push leaves the edge in sight.
        val push = { compose.onRoot().performTouchInput { swipe(center.copy(x = width * 0.3f), center.copy(x = width * 0.95f), 150) } }
        push()
        compose.waitForIdle()
        assertAside()
        push()
        compose.waitForIdle()
        assertAway()
        // It is still in the list, and opened from there it stands aside again after one push.
        compose.onNodeWithText("가짜 대화 1").performClick()
        compose.waitForIdle()
        assertThat(chats.pane).isEqualTo(Pane.CHAT)
        push()
        compose.waitForIdle()
        assertAside()
    }

    @Test
    fun aPushOnTheConversationsEdgePutsItAway_andALittleOneDoesNot() {
        show(Pane.LIST)
        val peek = peekOf(width, with(compose.density) { LIST_LEAST.toPx() })
        val from = width - peek * 0.9f
        fun push(share: Float) {
            compose.onRoot().performTouchInput { swipe(center.copy(x = from), center.copy(x = from + viewConfiguration.touchSlop + peek * share), 1_500) }
            compose.waitForIdle()
        }
        push(0.3f)
        assertAside()
        push(0.65f)
        assertAway()
    }

    @Test
    fun aPushOnTheListThatIsTakenBackLeavesTheConversationAside() {
        show(Pane.LIST)
        compose.onRoot().performTouchInput {
            down(center.copy(x = width * 0.2f))
            repeat(10) { moveBy(Offset(width * 0.04f, 0f), 30) }
            repeat(10) { moveBy(Offset(-width * 0.035f, 0f), 30) }
            advanceEventTime(300)
            up()
        }
        compose.waitForIdle()
        assertAside()
    }

    @Test
    fun fromABotsChatsAPushLeadsToTheTabBeforeAndNotTheConversationAway() {
        show(Pane.LIST)
        compose.onNodeWithText("메인").performClick()
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipe(center.copy(x = width * 0.1f), center.copy(x = width * 0.95f), 150) }
        compose.waitForIdle()
        assertThat(chats.tabs.last()).isEqualTo(ChatsView.ALL)
        assertAside()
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
