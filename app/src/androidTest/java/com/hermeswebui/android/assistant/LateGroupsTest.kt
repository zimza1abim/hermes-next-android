package com.hermeswebui.android.assistant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

/** The groups are read over a connection of their own and come after the chats: they still have to be seen. */
class LateGroupsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aGroupThatComesAfterTheChatsIsInSight() {
        val chats = MadeUpChats()
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
        compose.runOnIdle {
            chats.late = listOf(ChatRow("g", "늦게 온 그룹", "노바, 루나", 1_700_000_100.0, kind = ChatKind.ROOM, faces = listOf(RoomFace("nova", "노바", "nova", profile = "nova"))))
        }
        compose.waitForIdle()
        // Its heading: of the row itself a sliver is left even where it is out of sight.
        compose.onNodeWithText("그룹 대화").assertIsDisplayed()
    }
}
