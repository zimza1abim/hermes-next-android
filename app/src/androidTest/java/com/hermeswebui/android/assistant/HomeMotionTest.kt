package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.hermeswebui.android.R
import kotlin.math.abs
import org.junit.Rule
import org.junit.Test

/** Home puts the conversation's edge away and brings the whole list to its top. The bots and chats here are made up; there is no server. */
class HomeMotionTest {
    @get:Rule(order = 0)
    val animations = AnimationsOn()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val chats = MadeUpChats()

    private fun show() {
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
    }

    /** Whether [text] is on the page that shows; the one beside it may be built already and have the same chats. */
    private fun shows(text: String): Boolean {
        val width = compose.onRoot().fetchSemanticsNode().size.width
        return compose.onAllNodesWithText(text).fetchSemanticsNodes().any { it.boundsInRoot.run { left >= 0 && right in 1f..width.toFloat() && height > 0 } }
    }

    private fun button(label: Int) = compose.onNodeWithContentDescription(compose.activity.getString(label))
    private fun left(label: Int) = button(label).fetchSemanticsNode().boundsInRoot.left

    /** Where [of] is in each frame after [act]. */
    private fun frames(act: () -> Unit, of: () -> Float): List<Float> {
        compose.mainClock.autoAdvance = false
        val places = mutableListOf(of())
        act()
        repeat(60) {
            compose.mainClock.advanceTimeByFrame()
            places += of()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return places
    }

    @Test
    fun theListGrowsIntoTheRoomTheConversationLeaves() {
        show()
        val peek = peekOf(compose.onRoot().fetchSemanticsNode().size.width.toFloat(), with(compose.density) { LIST_LEAST.toPx() })
        val mark = { compose.onNodeWithContentDescription(APP_MARK).fetchSemanticsNode().boundsInRoot.left }
        val before = mark()
        val places = frames({ button(R.string.dock_chats).performClick() }) { left(R.string.chat_action_add) }
        assertThat(places.last() - places.first()).isWithin(2f).of(peek)
        // Never a jump: at its fastest a glide makes a tenth of the way in a frame, and it never turns back.
        places.zipWithNext().forEachIndexed { i, (a, b) -> assertWithMessage("frame $i of $places").that(b - a).isIn(Range.closed(-1f, peek * 0.15f)) }
        assertThat(mark()).isWithin(1f).of(before)
    }

    /** Pushed away by the finger, the conversation gives its room to the list step by step, and the rest of it once it is let go. */
    @Test
    fun theListGrowsWithTheFingerThatPushesTheConversationAway() {
        show()
        val peek = peekOf(compose.onRoot().fetchSemanticsNode().size.width.toFloat(), with(compose.density) { LIST_LEAST.toPx() })
        val before = left(R.string.chat_action_add)
        compose.onRoot().performTouchInput {
            down(Offset(width - peek * 0.9f, centerY))
            moveBy(Offset(viewConfiguration.touchSlop + 1f, 0f), 50)
        }
        val step = peek * 0.06f
        val held = List(10) {
            compose.onRoot().performTouchInput { moveBy(Offset(step, 0f), 50) }
            compose.waitForIdle()
            left(R.string.chat_action_add) - before
        }
        // The card is drawn a little smaller at the side, so it goes a trace further than the finger.
        held.zipWithNext().forEachIndexed { i, (a, b) -> assertWithMessage("step $i of $held").that(b - a).isWithin(step * 0.1f).of(step) }
        val places = frames({ compose.onRoot().performTouchInput { up() } }) { left(R.string.chat_action_add) }
        places.zipWithNext().forEachIndexed { i, (a, b) -> assertWithMessage("frame $i of $places").that(b - a).isIn(Range.closed(-1f, peek * 0.15f)) }
        assertThat(places.last() - before).isWithin(2f).of(peek)
        assertThat(chats.peek).isFalse()
    }

    @Test
    fun fromFarDownTheWholeListComesBackToItsTop() {
        show()
        repeat(4) { compose.onRoot().performTouchInput { swipeUp(durationMillis = 120) } }
        compose.waitForIdle()
        assertThat(shows("가짜 대화 0")).isFalse()
        button(R.string.dock_chats).performClick()
        compose.waitForIdle()
        assertThat(shows("가짜 대화 0") && shows("가짜 대화 1")).isTrue()
    }

    @Test
    fun fromABotTheWholeListComesInAtItsTopAndNoOtherBotLightsUpOnTheWay() {
        show()
        compose.onRoot().performTouchInput { swipeUp(durationMillis = 120) }
        compose.waitForIdle()
        compose.onNodeWithText("솔").performScrollTo().performClick()
        compose.waitForIdle()
        assertThat(chats.tabs).containsExactly("sol")
        button(R.string.dock_chats).performClick()
        compose.waitForIdle()
        assertThat(chats.tabs).containsExactly("sol", ChatsView.ALL).inOrder()
        assertThat(shows("가짜 대화 0") && shows("가짜 대화 1")).isTrue()
    }

    @Test
    fun theMarkLeadsToTheWholeListWithoutTheConversation() {
        show()
        compose.onNodeWithText("솔").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipeUp(durationMillis = 120) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(APP_MARK).performClick()
        compose.waitForIdle()
        assertThat(chats.peek).isFalse()
        assertThat(chats.tabs.last()).isEqualTo(ChatsView.ALL)
        assertThat(shows("가짜 대화 0") && shows("가짜 대화 1")).isTrue()
    }

    /** The list grows into the conversation's room while it goes there: it used to stop short by just that much, between two pages. */
    @Test
    fun fromABotBesideAConversationTheWholeListComesInWhole() {
        show()
        // A row built ahead has no place yet, and bounds are cut at the screen's edge.
        val place = { compose.onAllNodesWithText("가짜 대화 0").fetchSemanticsNodes().filter { it.layoutInfo.isPlaced }.minOf { it.positionInRoot.x } }
        button(R.string.dock_chats).performClick()
        compose.waitForIdle()
        val whole = place()
        compose.onNodeWithText("솔").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("가짜 대화 4").performClick()
        compose.waitForIdle()
        compose.runOnUiThread { chats.pane = Pane.LIST }
        compose.waitForIdle()
        button(R.string.dock_chats).performClick()
        compose.waitForIdle()
        assertThat(abs(place() - whole)).isLessThan(1f)
        assertThat(chats.tabs.last()).isEqualTo(ChatsView.ALL)
    }
}
