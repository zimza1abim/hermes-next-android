package com.hermeswebui.android.assistant

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** The keyboard belongs to the open conversation: what is opened from its top bar does not stand behind it. */
class KeyboardGoesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val chats = MadeUpChats()

    private fun keyboardShown(): Boolean {
        var shown = false
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            shown = ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        return shown
    }

    private fun writing() {
        chats.pane = Pane.CHAT
        // The window of the real screen: the keyboard takes room from it and does not push it up.
        compose.runOnUiThread {
            compose.activity.enableEdgeToEdge()
            @Suppress("DEPRECATION")
            compose.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        val shown = (1..2).any {
            compose.onNode(hasSetTextAction()).performClick()
            runCatching { compose.waitUntil(5_000) { keyboardShown() } }.isSuccess
        }
        assumeTrue("This device shows no keyboard", shown)
    }

    private fun goes() {
        compose.waitUntil(3_000) { !keyboardShown() }
        // And it stays away.
        Thread.sleep(600)
        assertThat(keyboardShown()).isFalse()
    }

    @Test
    fun withTheListAtTheTopLeft() {
        writing()
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.chat_list_cd)).performClick()
        goes()
        assertThat(chats.pane).isEqualTo(Pane.LIST)
    }

    @Test
    fun withTheMenuUnderTheName() {
        writing()
        // The name, not the face over it: that one leads to the bot's own page.
        compose.onNodeWithText("열린 대화").performTouchInput { click(bottomCenter.copy(y = bottom - 20f)) }
        goes()
        compose.onNodeWithText(compose.activity.getString(R.string.chat_action_new)).assertExists()
    }
}
