package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** A group stays at its last words, whatever takes room from it, until the user goes up to read. */
class GroupFollowsTest {
    @get:Rule(order = 0)
    val animations = AnimationsOn()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val nova = RoomMember("m1", "nova", "노바", "nova")
    private fun said(seq: Int, text: String) = RoomMessage(seq.toLong(), "e$seq", if (seq % 3 == 0) null else "m1", "노바", text, null)
    private var messages by mutableStateOf((1..12).map { said(it, "말 $it") })
    private var pending by mutableStateOf(emptyList<RoomOutgoing>())
    private var work by mutableStateOf(emptyList<RoomWork>())
    private var draft by mutableStateOf("")

    @Before
    fun open() {
        compose.setContent {
            val view = RoomView(RoomRow("r", "회의", listOf(nova), 1.0), messages, loading = false, driverState = RoomDriverState(work = work))
            ChatTheme {
                RoomPane(RoomScreenModel(RoomState(link = AssistantLink.Ready, driver = true, open = view, outgoing = pending), draft, RoomActions({}, { draft = it }, {}, {}, {}, {}, {}, onNoticeShown = {})))
            }
        }
        compose.waitForIdle()
    }

    private val field get() = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot

    /** The words end above the field, and not far from it. */
    private fun standsAtTheEnd(text: String) {
        compose.waitForIdle()
        val last = compose.onNodeWithText(text, substring = true).fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }
        assertThat(last).isAtMost(field.top)
        assertThat(field.top - last).isLessThan(with(compose.density) { androidx.compose.ui.unit.Dp(90f).toPx() })
    }

    private fun keyboard(height: Int) {
        compose.runOnUiThread {
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height)).setVisible(WindowInsetsCompat.Type.ime(), height > 0).build()
            fun tell(view: android.view.View) {
                if (view is AbstractComposeView) ViewCompat.dispatchApplyWindowInsets(view, insets)
                if (view is android.view.ViewGroup) (0 until view.childCount).forEach { tell(view.getChildAt(it)) }
            }
            tell(compose.activity.window.decorView)
        }
        compose.waitForIdle()
    }

    @Test
    fun theKeyboardDoesNotCoverTheLastWords() {
        standsAtTheEnd("말 12")
        val before = field.top
        keyboard(900)
        assertThat(field.top).isLessThan(before - 400)
        standsAtTheEnd("말 12")
        keyboard(0)
        standsAtTheEnd("말 12")
    }

    @Test
    fun aFieldThatGrowsDoesNotCoverThemEither() {
        draft = List(6) { "줄 $it" }.joinToString("\n")
        standsAtTheEnd("말 12")
    }

    @Test
    fun longWordsAndTheOnesAfterThemAreFollowed() {
        messages = messages + said(13, List(80) { "긴 말의 줄 $it" }.joinToString("\n"))
        standsAtTheEnd("긴 말의 줄 79")
        messages = messages + said(14, "그다음 말")
        standsAtTheEnd("그다음 말")
        // One that grows where it is, as a picture that arrives makes it.
        messages = messages.dropLast(1) + said(14, "그다음 말\n" + List(12) { "더 $it" }.joinToString("\n"))
        standsAtTheEnd("더 11")
    }

    @Test
    fun wordsThatComeWhileItIsStillMovingAreFollowed() {
        compose.mainClock.autoAdvance = false
        (13..17).forEach { n ->
            work = if (n % 2 == 0) emptyList() else listOf(RoomWork("m1", queued = false, tool = null))
            messages = messages + said(n, "말 $n " + "길게 ".repeat(40))
            repeat(6) { compose.mainClock.advanceTimeByFrame() }
        }
        work = emptyList()
        compose.mainClock.autoAdvance = true
        standsAtTheEnd("말 17")
    }

    @Test
    fun whoReadsFurtherUpIsLeftThereUntilTheyWriteSomething() {
        messages = (1..40).map { said(it, "말 $it") }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipeDown(startY = centerY, endY = centerY + height * 0.3f) }
        compose.waitForIdle()
        messages = messages + said(41, "새로 온 말")
        keyboard(900)
        assertThat(compose.onAllNodesWithText("새로 온 말").fetchSemanticsNodes()).isEmpty()
        pending = listOf(RoomOutgoing("p1", "r", "내가 쓴 말", sending = true))
        standsAtTheEnd("내가 쓴 말")
    }
}
