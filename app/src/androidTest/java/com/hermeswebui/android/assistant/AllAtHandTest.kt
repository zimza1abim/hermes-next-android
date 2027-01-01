package com.hermeswebui.android.assistant

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.voice.CallTopBar
import com.hermeswebui.android.assistant.voice.VoicePhase
import com.hermeswebui.android.assistant.voice.VoiceState
import org.junit.Rule
import org.junit.Test

/** What is done with a finger: pulling a list, going back, a menu in a call, one model out of hundreds. Nothing here has a server. */
class AllAtHandTest {
    @get:Rule(order = 0)
    val animations = AnimationsOn()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int) = compose.activity.getString(id)

    @Test
    fun theListPulledDownIsReadAgain() {
        val chats = MadeUpChats()
        compose.setContent { chats.Screen() }
        compose.onNodeWithText("가짜 대화 0").performTouchInput { swipeDown(startY = top, endY = top + 1_400f, durationMillis = 400) }
        compose.waitUntil(5_000) { "read again" in chats.saved }
        assertThat(chats.saved.count { it == "read again" }).isEqualTo(1)
    }

    @Test
    fun aPageFollowsTheBackGestureAndOnlyGoesWhenItIsMeant() {
        val chats = MadeUpChats().apply { pane = Pane.THEME }
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        val left = { compose.onNodeWithText(text(R.string.menu_theme_note)).getUnclippedBoundsInRoot().left }
        val back = compose.activity.onBackPressedDispatcher
        fun move(progress: Float) = BackEventCompat(0f, 500f, progress, BackEventCompat.EDGE_LEFT)
        val whole = left()
        compose.runOnUiThread { back.dispatchOnBackStarted(move(0f)); back.dispatchOnBackProgressed(move(0.9f)) }
        compose.waitUntil(5_000) { left() > whole }
        compose.runOnUiThread { back.dispatchOnBackCancelled() }
        compose.waitUntil(5_000) { left() == whole }
        assertThat(chats.pane).isEqualTo(Pane.THEME)
        compose.runOnUiThread { back.dispatchOnBackStarted(move(0f)); back.dispatchOnBackProgressed(move(0.9f)) }
        compose.runOnUiThread { back.onBackPressed() }
        compose.waitUntil(5_000) { chats.pane == Pane.MENU }
    }

    @Test
    fun whatACallCanDoIsInAMenuByName() {
        val done = mutableListOf<String>()
        val state = mutableStateOf(VoiceState(phase = VoicePhase.Listening, speakerOn = false))
        compose.setContent {
            ChatTheme { CallTopBar(state.value, "아주아주아주아주아주아주 긴 이름을 가진 봇입니다", null, 1L, Color.White, { done += "settings" }, { done += "speaker" }, { done += "subtitles" }) }
        }
        listOf(R.string.voice_menu_speaker to "speaker", R.string.voice_menu_subtitles_off to "subtitles", R.string.voice_topbar_settings_label to "settings").forEach { (label, what) ->
            // A long name does not push it off the screen.
            compose.onNodeWithContentDescription(text(R.string.voice_menu)).assertIsDisplayed().performClick()
            compose.onNodeWithText(text(label)).performClick()
            compose.waitForIdle()
            assertThat(done.last()).isEqualTo(what)
        }
        // It says what a tap will do, not what is.
        state.value = state.value.copy(speakerOn = true, subtitlesOn = false)
        compose.onNodeWithContentDescription(text(R.string.voice_menu)).performClick()
        compose.onNodeWithText(text(R.string.voice_menu_earpiece)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.voice_menu_subtitles_on)).assertIsDisplayed()
    }

    @Test
    fun oneOfHundredsOfModelsIsFoundAndPicked() {
        val picked = mutableListOf<AssistantModel?>()
        val all = List(4) { p -> CatalogProvider("maker$p", "만든 곳 $p", List(80) { AssistantModel("maker$p", "made-up-$p-$it") }) }
        val actions = AssistantActions(
            onDraft = {}, onMode = {}, onModel = { picked += it }, onEffort = {}, onBrowseModels = {}, onSend = {}, onStop = {}, onAgain = {}, onClose = {},
            onNewChat = {}, onRetry = {}, onApprove = { _, _ -> }, onOpenApp = {}, onReplace = {}, onPickPhotos = {}, onTakePhoto = {}, onRemovePhoto = {}, thumbnail = { null },
        )
        compose.setContent { AssistantScreen(AssistantState(link = AssistantLink.Ready), "", AssistantMode.ASK, emptyList(), 0, false, ModelChoice(emptyList(), ChatSetup(), Catalog(all)), actions) }
        compose.onNodeWithText(text(R.string.assistant_model_default)).performClick()
        compose.onNodeWithText(text(R.string.assistant_model_all)).performClick()
        compose.waitForIdle()
        // The makers alone, until one is tapped.
        assertThat(compose.onAllNodesWithText("made-up-", substring = true).fetchSemanticsNodes()).isEmpty()
        compose.onNodeWithText("만든 곳 3").performClick()
        compose.waitForIdle()
        // Only what is in sight was made.
        assertThat(compose.onAllNodesWithText("made-up-", substring = true).fetchSemanticsNodes().size).isLessThan(20)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("made-up-3-79"))
        compose.onNodeWithText("made-up-3-79").performClick()
        assertThat(picked.single()?.model).isEqualTo("made-up-3-79")
    }
}
