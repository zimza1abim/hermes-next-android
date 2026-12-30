package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.junit.Rule
import org.junit.Test

/** One message follows another: sending must not put the keyboard away. The bots here are made up; there is no server. */
class KeyboardStaysTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var draft by mutableStateOf("")
    private val sent = mutableListOf<String>()

    private fun send() {
        sent += draft
        draft = ""
    }

    private fun keyboardShown(): Boolean {
        var shown = false
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            shown = ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        return shown
    }

    private fun writeTwoInARow() {
        val field = compose.onNode(hasSetTextAction())
        val button = compose.activity.getString(R.string.room_send_cd)
        field.performClick()
        compose.waitUntil(5_000) { keyboardShown() }
        listOf("첫 번째", "두 번째", "세 번째").forEachIndexed { index, text ->
            compose.onNode(hasSetTextAction()).performTextInput(text)
            compose.onNodeWithContentDescription(button).performClick()
            assertThat(sent).hasSize(index + 1)
            // Not even for a moment: a keyboard that goes and comes back makes the whole chat jump.
            repeat(40) {
                assertThat(keyboardShown()).isTrue()
                Thread.sleep(20)
            }
            compose.onNode(hasSetTextAction()).assertIsFocused()
            assertThat(draft).isEmpty()
        }
        assertThat(sent).containsExactly("첫 번째", "두 번째", "세 번째").inOrder()
    }

    @Test
    fun inAChatWithABot() {
        val actions = AssistantActions(
            onDraft = { draft = it }, onMode = {}, onModel = {}, onEffort = {}, onBrowseModels = {}, onSend = ::send, onStop = {}, onAgain = {}, onClose = {},
            onNewChat = {}, onRetry = {}, onApprove = { _, _ -> }, onOpenApp = {}, onReplace = {}, onPickPhotos = {}, onTakePhoto = {}, onRemovePhoto = {}, thumbnail = { null },
        )
        compose.setContent { HermesTheme { Footer(AssistantState(link = AssistantLink.Ready), draft, AssistantMode.ASK, emptyList(), 0, conversation = true, actions = actions, keepsKeyboard = true) } }
        writeTwoInARow()
    }

    @Test
    fun inAGroup() {
        val room = RoomRow("room", "가짜 그룹", listOf(RoomMember("m1", "nova", "노바"), RoomMember("m2", "luna", "루나")), updatedAt = null)
        val actions = RoomActions(onBack = {}, onDraft = { draft = it }, onSend = ::send, onResend = {}, onWithdraw = {}, onRetry = {}, onOpenApp = {}, onNoticeShown = {})
        compose.setContent { HermesTheme { RoomPane(RoomScreenModel(RoomState(rooms = listOf(room), open = RoomView(room, loading = false, driver = true)), draft, actions)) } }
        writeTwoInARow()
    }
}
