package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

/** Files bots hand over in a group are cards, as in a chat with one of them. All made up; there is no server. */
class GroupFilesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val room = RoomRow("r", "가짜 그룹", listOf(RoomMember("m1", "nova", "노바"), RoomMember("m2", "nova", "먼 봇", remote = true)), 1.0)

    private fun show(vararg messages: RoomMessage): MadeUpChats {
        val chats = MadeUpChats(group = RoomView(room, messages.toList(), loading = false)).apply { pane = Pane.ROOM }
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        return chats
    }

    @Test
    fun aFileOfABotHereIsFetchedAsThatBot() {
        val chats = show(RoomMessage(1, "e1", "m1", "노바", "다 됐어\nMEDIA:/home/bot/out/report.pdf", 1.0))
        compose.onNodeWithText("/home/bot", substring = true).assertDoesNotExist()
        compose.onNodeWithText("report.pdf").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertThat(chats.saved).containsExactly("nova:/home/bot/out/report.pdf")
        compose.onNodeWithText(MadeUpChats.SAVING).assertIsDisplayed()
    }

    @Test
    fun aFilePutInFromTheDesktopCanBeFetchedAlsoWithoutAWord() {
        val chats = show(RoomMessage(1, "e1", null, null, "", 1.0, listOf(RoomFile("att_1", "계획.pdf"), RoomFile("att_2", "왜?.txt"))))
        compose.onNodeWithText("왜?.txt").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertThat(chats.saved).containsExactly("e1:왜?.txt")
    }

    @Test
    fun nothingABotOfAnotherMachineNamesIsAskedOfThisServer() {
        val chats = show(RoomMessage(1, "e1", "m2", "먼 봇", "여기\nMEDIA:/etc/report.pdf\nMEDIA:/etc/shot.png", 1.0))
        compose.onNodeWithText("/etc", substring = true).assertDoesNotExist()
        compose.onNodeWithText("shot.png").assertIsDisplayed()
        compose.onNodeWithText("report.pdf").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertThat(chats.saved + chats.asked).isEmpty()
    }
}
