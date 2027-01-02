package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.junit.Rule
import org.junit.Test

/** What bots look into. The bots, the questions and what was found are made up. */
class DiscoverPageTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun tap(words: String) { compose.onNodeWithText(words).performScrollTo().performClick(); compose.waitForIdle() }

    private fun show(vararg items: Discovery): MadeUpChats {
        val chats = MadeUpChats().apply { discover = DiscoverView(items.toList()) }
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        chats.pane = Pane.READ
        compose.waitForIdle()
        return chats
    }

    private fun item(id: String, question: String, stage: DiscoverStage) = Discovery(id, "c$id", "nova", question, DiscoverKind.EXPLAIN, listOf(DiscoverPlace.WEB), stage, System.currentTimeMillis(), plan = listOf("설치비", "지원금"))

    @Test
    fun aQuestionIsAskedOfABotWithWhatItCan() {
        val chats = show()
        tap(text(R.string.discover_idea_1))
        val field = compose.onNode(hasSetTextAction() and hasContentDescription(text(R.string.discover_question_hint)))
        field.performTextClearance()
        compose.onNodeWithText(text(R.string.discover_make_plan)).assertIsNotEnabled()
        field.performTextInput("태양광?")
        compose.onNodeWithText(text(R.string.discover_place_papers)).assertDoesNotExist()
        tap("노바")
        tap(text(R.string.discover_place_papers))
        tap(text(R.string.discover_kind_compare))
        compose.onNodeWithText(text(R.string.discover_make_plan)).performClick()
        compose.waitForIdle()
        assertThat(chats.saved).containsExactly("start 태양광? compare [web, papers] nova")
    }

    @Test
    fun eachBrowserIsPickedByItsNameAndSaysWhatItNeeds() {
        val chats = show()
        chats.hasPlaces = listOf(DiscoverPlace.WEB, DiscoverPlace.BROWSER, DiscoverPlace.EGO)
        tap(text(R.string.discover_idea_1))
        tap("노바")
        compose.onNodeWithText(text(R.string.discover_where_note)).assertExists()
        tap(text(R.string.discover_place_ego))
        compose.onNodeWithText(text(R.string.discover_ego_note)).assertExists()
        tap(text(R.string.discover_place_browser))
        compose.onNodeWithText(text(R.string.discover_browsers_note)).assertExists()
        tap(text(R.string.discover_place_ego))
        compose.onNodeWithText(text(R.string.discover_browser_note)).assertExists()
        tap(text(R.string.discover_place_web))
        compose.onNodeWithText(text(R.string.discover_make_plan)).performClick()
        compose.waitForIdle()
        assertThat(chats.saved.single()).endsWith("explain [browser] nova")
    }

    @Test
    fun aPlanWaitsForAYesAndCanBeChanged() {
        val chats = show(item("p", "태양광?", DiscoverStage.PLANNED))
        compose.onNodeWithText("지원금").assertIsDisplayed()
        tap(text(R.string.routine_edit))
        compose.onNode(hasSetTextAction()).performTextInput("동의도")
        compose.onNodeWithText(text(R.string.menu_cron_edit_schedule_save)).performClick()
        compose.waitForIdle()
        tap(text(R.string.discover_go))
        assertThat(chats.saved).containsExactly("revise p 동의도", "go p").inOrder()
    }

    @Test
    fun whatWasFoundIsReadWithItsSourcesAndCanBeDeleted() {
        val found = item("d", "태양광?", DiscoverStage.DONE).copy(conclusion = "달 만해요", body = "## 값\n싸졌어요 [1]", sources = listOf(DiscoverSource(1, "지원 안내", "https://www.a.example/x")), seen = false)
        val chats = show(item("b", "청소기?", DiscoverStage.SEARCHING).copy(looked = listOf("b.example"), lookedAt = 3), found)
        compose.onNodeWithText(text(R.string.discover_looked, 3), substring = true).assertIsDisplayed()
        tap("태양광?")
        compose.onNodeWithText("달 만해요").assertIsDisplayed()
        tap("지원 안내")
        compose.onNodeWithText(text(R.string.discover_talk)).performClick()
        assertThat(chats.saved).containsExactly("seen d", "source https://www.a.example/x", "talk d").inOrder()
        compose.onNodeWithContentDescription(text(R.string.chat_action_more)).performClick()
        compose.onNodeWithText(text(R.string.menu_cron_delete)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.discover_delete_title)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.menu_cron_delete_confirm)).performClick()
        compose.waitForIdle()
        assertThat(chats.saved.last()).isEqualTo("forget d")
        // Its page went with it.
        compose.onNodeWithText("청소기?").assertIsDisplayed()
    }

    @Test
    fun theOtherHalfIsWhatIsToBeRead() {
        val chats = show()
        compose.onNodeWithText(text(R.string.read_later)).performClick(); compose.waitForIdle()
        assertThat(chats.reads).isTrue()
        compose.onNodeWithText(text(R.string.read_folder_pick)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.discover_half)).performClick(); compose.waitForIdle()
        compose.onNodeWithText(text(R.string.discover_empty_title)).assertIsDisplayed()
    }
}
