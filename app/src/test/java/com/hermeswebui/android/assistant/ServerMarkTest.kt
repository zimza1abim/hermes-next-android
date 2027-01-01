package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.core.security.sha256Hex
import org.junit.Test

class ServerMarkTest {
    @Test
    fun `a server is told from another without naming it`() {
        val mark = ServerMark.of("https://user:secret@Home.example/hermes/")
        assertThat(mark).isEqualTo(ServerMark.of(" https://user:secret@home.example/hermes"))
        assertThat(mark).isNotEqualTo(ServerMark.of("https://home.example/other"))
        listOf("home", "secret", "http").forEach { assertThat(mark).doesNotContain(it) }
        assertThat(ServerMark.of("  ")).isNull()
        assertThat(ServerMark.of(null)).isNull()
    }

    /** Files and settings on the phone are kept under these names: another way to write them would lose them all. */
    @Test
    fun `the names things are kept under stay the same`() {
        assertThat(sha256Hex("abc")).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        assertThat(ServerMark.of("abc")).isEqualTo("ba7816bf8f01cfea")
    }

    @Test
    fun `words that were not posted come back before what was written since`() {
        assertThat(RoomController.returned("보낸 말", "")).isEqualTo("보낸 말")
        assertThat(RoomController.returned("보낸 말", "쓰던 말")).isEqualTo("보낸 말\n쓰던 말")
    }
}
