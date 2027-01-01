package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.junit.Rule
import org.junit.Test

/** A phone on its side, half a screen or large letters: what does not fit is scrolled to and not cut off. */
class SmallWindowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theWayOutOfAnEmptyPageCanBeReached() {
        var again = 0
        compose.setContent { ChatTheme { Box(Modifier.height(160.dp).width(320.dp)) { EmptyState("불러오지 못했어요", "연결을 확인해 주세요", "다시 시도", { again++ }) } } }
        compose.onNodeWithText("다시 시도").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertThat(again).isEqualTo(1) }
    }

    @Test
    fun aNewChatsModelCanBeReached() {
        val chats = MadeUpChats(AssistantState(link = AssistantLink.Ready, profiles = MadeUpChats.OPEN.profiles)).apply { pane = Pane.CHAT }
        compose.setContent { Box(Modifier.height(300.dp)) { chats.Screen() } }
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.assistant_model_chip_cd)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aFieldSaysWhatItIsForAndWhatIsWrongWithIt() {
        val words = androidx.compose.runtime.mutableStateOf("")
        compose.setContent {
            ChatTheme {
                androidx.compose.foundation.layout.Column {
                    InkField(words.value, { words.value = it }, "서버 주소", note = if (words.value.startsWith("http")) "맞아요" else "http로 시작해야 해요", wrong = !words.value.startsWith("http"))
                    InkField("노바", {}, null, hint = "예: 한채린")
                    PillButton("저장", filled = true, enabled = words.value.startsWith("http")) {}
                }
            }
        }
        compose.onNodeWithText("http로 시작해야 해요").assertIsDisplayed()
        compose.onNodeWithText("저장").assertIsNotEnabled()
        // The name is part of the field, so it is found and read by it; without one the example stands in, also when it is filled.
        compose.onNodeWithText("서버 주소").performTextInput("https://a.example")
        compose.onNodeWithText("맞아요").assertIsDisplayed()
        compose.onNodeWithText("저장").assertIsEnabled()
        compose.onNodeWithContentDescription("예: 한채린").assertIsDisplayed()
    }
}
