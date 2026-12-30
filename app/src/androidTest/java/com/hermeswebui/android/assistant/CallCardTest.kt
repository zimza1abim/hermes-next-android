package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.voice.CallRecord
import com.hermeswebui.android.assistant.voice.Speaker
import com.hermeswebui.android.assistant.voice.VoiceLine
import org.junit.Rule
import org.junit.Test

/** After a call the chat shows its summary; what was said word for word is there for whoever opens it. The call is made up. */
class CallCardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val record = CallRecord.text(
        "02:11", "노바", titled = true,
        lines = listOf(
            VoiceLine(Speaker.BOT, "응, 백업 지우는 것 때문에 전화한 거지?"),
            VoiceLine(Speaker.ME, "응 그거 그냥 지워 줘"),
            VoiceLine(Speaker.BOT, "오래된 백업 세 개 지웠어."),
            VoiceLine(Speaker.ME, "일요일마다 자동으로 지우게 해 줘. 다섯 개만 남기고"),
        ),
    )
    private val summary = "**핵심**\n- 오래된 백업을 지워 디스크를 비웠어요.\n\n**지시한 것**\n- 오래된 백업 3개 지우기: 끝남\n- 일요일마다 자동으로 지우고 5개만 남기기: 아직\n\n**남은 일**\n- 자동 삭제 예약하기"

    private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun show(state: AssistantState) {
        val chats = MadeUpChats(state).apply { pane = Pane.CHAT }
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
    }

    private fun opensAndCloses() {
        val said = "일요일마다 자동으로 지우게 해 줘. 다섯 개만 남기고"
        val card = compose.onNodeWithText(text(R.string.voice_record_open), substring = true)
        card.assertIsDisplayed().assertTextContains(text(R.string.voice_record_minutes, 2, 11), substring = true)
        compose.onNodeWithText("오래된 백업을 지워 디스크를 비웠어요.", substring = true).assertIsDisplayed()
        compose.onNodeWithText(said).assertDoesNotExist()

        card.performClick()
        compose.onNodeWithText(said).assertIsDisplayed()
        // What the app asks Hermes for is not something the person said.
        compose.onNodeWithText("새로 실행하거나", substring = true).assertDoesNotExist()

        Espresso.pressBack()
        compose.waitForIdle()
        compose.onNodeWithText(said).assertDoesNotExist()
        card.assertIsDisplayed()
    }

    @Test
    fun aCallJustEndedIsACardWithItsSummaryUnderIt() {
        show(MadeUpChats.OPEN.copy(history = emptyList(), turns = listOf(AssistantTurn("call", AssistantMode.ASK, record, record, TurnStatus.DONE, final = summary))))
        opensAndCloses()
    }

    @Test
    fun aCallReadBackFromTheServerIsTheSameCard() {
        show(MadeUpChats.OPEN.copy(history = listOf(HistoryRow(HistoryRole.USER, record), HistoryRow(HistoryRole.ASSISTANT, summary))))
        opensAndCloses()
    }
}
