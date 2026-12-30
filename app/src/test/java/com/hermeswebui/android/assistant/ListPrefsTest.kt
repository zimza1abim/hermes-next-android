package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ListPrefsTest {

    @Test
    fun `bots stand in the user's order and a new one comes last`() {
        val bots = listOf(null, "nova", "juno", "atlas")
        assertThat(orderedBots(bots, emptyList())).isEqualTo(bots)
        assertThat(orderedBots(bots, listOf("juno", MAIN_BOT, "gone"))).containsExactly("juno", null, "nova", "atlas").inOrder()
    }

    @Test
    fun `arranging keeps the place of a bot the server does not list right now`() {
        assertThat(keepOrder(listOf("nova", null), listOf(MAIN_BOT, "away", "nova"))).containsExactly("nova", MAIN_BOT, "away").inOrder()
    }

    @Test
    fun `a carried bot lands on the place it is over`() {
        assertThat(stripPlace(from = 1, dx = 0f, cell = 100f, count = 4)).isEqualTo(1)
        assertThat(stripPlace(from = 1, dx = 160f, cell = 100f, count = 4)).isEqualTo(3)
        assertThat(stripPlace(from = 1, dx = -900f, cell = 100f, count = 4)).isEqualTo(0)
        assertThat(moved(listOf("a", "b", "c", "d"), 0, 2)).containsExactly("b", "c", "a", "d").inOrder()
        assertThat(moved(listOf("a", "b", "c", "d"), 3, 0)).containsExactly("d", "a", "b", "c").inOrder()
    }

    @Test
    fun `a group is unread only for what came after it was last seen here`() {
        val room = RoomRow("r", "Team", emptyList(), 100.0)
        // The first time the list is read nothing is news.
        assertThat(roomUnread(room, emptyMap())).isFalse()
        val read = readMarks(listOf(room), open = null, read = emptyMap())
        assertThat(roomUnread(room, read)).isFalse()
        val later = room.copy(updatedAt = 130.0)
        assertThat(roomUnread(later, readMarks(listOf(later), open = null, read = read))).isTrue()
        // It is open: what its log shows is read, also before the list itself was read again.
        val open = readMarks(listOf(room), RoomView(room, lastAt = 130.0), read)
        assertThat(roomUnread(later, open)).isFalse()
        assertThat(roomUnread(room.copy(updatedAt = 131.0), open)).isTrue()
    }

    @Test
    fun `the bot that wrote last stands for its group`() {
        val faces = listOf("a", "b", "c").map { RoomFace(it, it, it, it, own = false) }
        assertThat(speakerFirst(faces, "c").map { it.id }).containsExactly("c", "a", "b").inOrder()
        assertThat(speakerFirst(faces, null)).isEqualTo(faces)
        assertThat(speakerFirst(faces, "gone")).isEqualTo(faces)
    }
}
