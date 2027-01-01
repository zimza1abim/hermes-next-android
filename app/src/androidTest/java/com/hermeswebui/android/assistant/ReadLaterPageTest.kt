package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.junit.Rule
import org.junit.Test

/** What is kept to be read, in a folder that exists nowhere. */
class ReadLaterPageTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun tap(words: String) { compose.onNodeWithText(words).performClick(); compose.waitForIdle() }
    private fun press(id: Int) { compose.onNodeWithContentDescription(text(id)).performClick(); compose.waitForIdle() }

    private fun show(view: ReadLaterView): MadeUpChats {
        val chats = MadeUpChats().apply { reading = view; reads = true }
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        chats.pane = Pane.READ
        compose.waitForIdle()
        return chats
    }

    private fun item(name: String, minutes: Int?, read: Boolean = false, summary: String? = "$name 요약") = ReadItem("/n/$name.md", name, "https://a.example/$name", summary, "2027-01-01", read, minutes, "## 핵심\n- $name 내용")

    @Test
    fun aFolderIsLookedForAndPicked() {
        val chats = show(ReadLaterView())
        tap(text(R.string.read_folder_pick))
        tap(text(R.string.read_folder_look))
        tap("책")
        compose.onNodeWithText("/home/책").assertIsDisplayed()
        tap(text(R.string.read_folder_here))
        assertThat(chats.reading.folder).isEqualTo("/home/책")
        compose.onNodeWithText(text(R.string.read_none_title)).assertIsDisplayed()
    }

    @Test
    fun aLinkIsAdded() {
        val chats = show(ReadLaterView(folder = "/n", items = listOf(item("허브", 6))))
        press(R.string.read_add)
        compose.onNode(hasSetTextAction()).performTextInput("a.example/new")
        tap(text(R.string.menu_cron_edit_schedule_save))
        assertThat(chats.saved).containsExactly("save https://a.example/new null")
    }

    @Test
    fun onlyWhatFitsTheTimeIsShown() {
        show(ReadLaterView(folder = "/n", items = listOf(item("짧은 글", 4), item("긴 글", 25), item("모르는 글", null))))
        tap(text(R.string.read_minutes, 5))
        compose.onNodeWithText("짧은 글").assertIsDisplayed()
        compose.onNodeWithText("긴 글").assertDoesNotExist()
        tap(text(R.string.read_minutes, 5))
        compose.onNodeWithText("긴 글").assertExists()
    }

    @Test
    fun oneIsReadSummedUpAndPutAway() {
        val chats = show(ReadLaterView(folder = "/n", items = listOf(item("허브", 6), item("달리기", 3, summary = null).copy(text = "")), asked = emptySet()))
        tap("허브")
        compose.onNodeWithText("허브 요약").assertIsDisplayed()
        compose.onNodeWithText("허브 내용", substring = true).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.read_talk)).performScrollTo().performClick()
        tap(text(R.string.read_source))
        tap(text(R.string.read_mark))
        tap("달리기")
        tap(text(R.string.read_sum))
        assertThat(chats.saved).containsExactly("open /n/허브.md", "talk /n/허브.md", "source https://a.example/허브", "/n/허브.md read true", "open /n/달리기.md", "sum /n/달리기.md").inOrder()
        chats.reading = chats.reading.copy(asked = setOf("/n/달리기.md"))
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.read_asked)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.read_sum)).assertDoesNotExist()
    }
}
