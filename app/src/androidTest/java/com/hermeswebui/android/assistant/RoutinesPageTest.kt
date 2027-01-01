package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import java.time.OffsetDateTime
import org.junit.Rule
import org.junit.Test

/** The dock and the routines it leads to. The bots, the routines and what they brought are made up. */
class RoutinesPageTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int) = compose.activity.getString(id)
    private fun tap(words: String) { compose.onNodeWithText(words).performClick(); compose.waitForIdle() }
    private fun dock(label: Int) = compose.onNodeWithContentDescription(text(label))

    private fun show(pane: Pane = Pane.CRON, set: MadeUpChats.() -> Unit = {}): MadeUpChats {
        val chats = MadeUpChats().apply(set)
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        // Gone to from the chats, as on a phone. Two lists built in the same frame trip over each other here: the
        // test's dispatcher runs the one's scrolling while the other is being measured.
        chats.pane = pane
        compose.waitForIdle()
        return chats
    }

    private val later = CronJob("j1", "아침 브리핑", "0 7 * * *", OffsetDateTime.now().plusDays(1).toString(), "error", false, "nova", scheduleExpr = "0 7 * * *", task = "날씨와 일정을 알려 줘", lastError = "메일에 로그인하지 못했어요")
    private val off = CronJob("j2", "장보기 목록", "0 10 * * 6", null, null, true, "main", scheduleExpr = "0 10 * * 6", task = "장볼 것을 모아 줘")

    @Test
    fun theDockLeadsToEachPlaceAndBackLeadsToTheChats() {
        val chats = show(Pane.LIST)
        dock(R.string.dock_chats).assertIsSelected()
        listOf(R.string.dock_discover to Pane.READ, R.string.menu_cron_title to Pane.CRON, R.string.dock_chats to Pane.LIST).forEach { (label, pane) ->
            dock(label).performClick()
            compose.waitForIdle()
            assertThat(chats.pane).isEqualTo(pane)
            dock(label).assertIsSelected()
        }
        chats.pane = Pane.CRON
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertThat(chats.pane).isEqualTo(Pane.LIST)
    }

    @Test
    fun theMenuStandsAtTheTopRightOfEachPlaceAndBackLeadsThereAgain() {
        val chats = show(Pane.LIST) { peek = false }
        listOf(Pane.LIST, Pane.READ, Pane.CRON).forEach { from ->
            chats.pane = from
            compose.waitForIdle()
            val menu = compose.onNodeWithContentDescription(text(R.string.menu_title))
            val place = menu.fetchSemanticsNode().boundsInRoot
            val page = compose.onRoot().fetchSemanticsNode().boundsInRoot
            assertThat(place.left).isGreaterThan(page.width * 0.8f)
            assertThat(place.bottom).isLessThan(page.height * 0.2f)
            menu.performClick()
            compose.waitForIdle()
            assertThat(chats.pane).isEqualTo(Pane.MENU)
            // It has the screen to itself, as the pages it leads to.
            dock(R.string.dock_chats).assertDoesNotExist()
            compose.onNodeWithContentDescription(text(R.string.menu_back_cd)).performClick()
            compose.waitForIdle()
            assertThat(chats.pane).isEqualTo(from)
        }
    }

    @Test
    fun aNewRoutineIsFilledInAndSaved() {
        val chats = show()
        compose.onNodeWithText(text(R.string.menu_cron_action_new)).performClick(); compose.waitForIdle()
        // Nothing to do yet, so nothing to make.
        compose.onNodeWithText(text(R.string.routine_make)).assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasContentDescription(text(R.string.routine_task_hint))).performTextInput("오늘 날씨를 알려 줘")
        compose.onNodeWithText(text(R.string.routine_weekly)).performScrollTo().performClick()
        compose.waitForIdle()
        // A week without a day is no time.
        compose.onNodeWithText(text(R.string.routine_make)).assertIsNotEnabled()
        listOf("월", "목").forEach { compose.onNodeWithText(it).performScrollTo().performClick() }
        compose.onNodeWithText("노바").performScrollTo().performClick()
        chats.refusal = "서버가 받지 않았어요"
        tap(text(R.string.routine_make))
        compose.onNodeWithText("서버가 받지 않았어요").performScrollTo().assertIsDisplayed()
        chats.refusal = null
        tap(text(R.string.routine_make))
        val draft = chats.drafts.last()
        assertThat(draft).isEqualTo(RoutineDraft("오늘 날씨를 알려 줘", RoutineTime(Rhythm.WEEKLY, 9, 0, setOf(1, 4)), "nova"))
        compose.onNodeWithText(text(R.string.routine_make)).assertDoesNotExist()
    }

    @Test
    fun whatWasWrittenIsNotLostWithoutAQuestion() {
        show { jobs = listOf(later) }
        compose.onNodeWithContentDescription(text(R.string.menu_cron_action_new)).performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasContentDescription(text(R.string.routine_task_hint))).performTextInput("날씨")
        compose.onNodeWithContentDescription(text(R.string.menu_back_cd)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.bot_unsaved_title)).assertIsDisplayed()
        tap(text(R.string.bot_unsaved_leave))
        compose.onNodeWithText("아침 브리핑").assertIsDisplayed()
    }

    @Test
    fun aRoutineShowsWhatItDoesWhyItFailedAndItsRuns() {
        val chats = show { jobs = listOf(later, off); runs = listOf(CronRun("local-1", "아침 브리핑", "맑음", 1_790_000_000.0, false), CronRun("cron_output:j1:1", "x", null, 1_790_000_000.0, false)) }
        compose.onNodeWithText(text(R.string.routine_failed)).assertIsDisplayed()
        tap(text(R.string.menu_cron_resume))
        tap("아침 브리핑")
        compose.onNodeWithText("날씨와 일정을 알려 줘").assertIsDisplayed()
        compose.onNodeWithText("노바 · 매일 오전 7시").assertIsDisplayed()
        // The page has the screen to itself.
        compose.onNodeWithContentDescription(text(R.string.dock_chats)).assertDoesNotExist()
        tap(text(R.string.menu_cron_run_now))
        compose.onNodeWithText("메일에 로그인하지 못했어요").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(text(R.string.routine_repair)).performScrollTo().performClick()
        compose.onNodeWithText("맑음").performScrollTo().performClick()
        compose.waitForIdle()
        assertThat(chats.saved).containsExactly("j2 paused false", "j1 run", "j1 repair", "run local-1").inOrder()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertThat(chats.pane).isEqualTo(Pane.CRON)
        compose.onNodeWithText("장보기 목록").assertIsDisplayed()
    }

    @Test
    fun aRoutineIsDeletedOnlyAfterAQuestionAndItsPageGoesWithIt() {
        val chats = show { jobs = listOf(later, off) }
        tap("아침 브리핑")
        compose.onNodeWithContentDescription(text(R.string.chat_action_more)).performClick()
        tap(text(R.string.menu_cron_delete))
        assertThat(chats.saved).isEmpty()
        compose.onAllNodesWithText(text(R.string.menu_cron_delete_confirm)).run { get(fetchSemanticsNodes().size - 1) }.performClick()
        compose.waitForIdle()
        assertThat(chats.saved).containsExactly("j1 deleted")
        chats.jobs = listOf(off)
        compose.waitForIdle()
        compose.onNodeWithText("장보기 목록").assertIsDisplayed()
    }

    @Test
    fun whatCameOfARoutineIsOnTopAndOpensItsChat() {
        val chats = show { jobs = listOf(off) + List(12) { off.copy(id = "more$it", name = "루틴 $it") } }
        // It comes while the page is being looked at.
        chats.results = listOf(RoutineResult("s1", "j1", "점심 뉴스", 1_790_000_000.0, "소식 세 가지를 골랐어요", unread = true, running = false, profile = "nova"))
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.routine_news)).assertIsDisplayed()
        tap("점심 뉴스")
        assertThat(chats.saved).containsExactly("result s1")
    }
}
