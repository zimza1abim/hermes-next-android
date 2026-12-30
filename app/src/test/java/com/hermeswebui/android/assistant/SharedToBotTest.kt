package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SharedToBotTest {
    @Test
    fun `only what another app hands over is taken`() {
        val own = "dev.hermes.next.github"
        assertThat(SharedToBot.isForeign("content", "media", own)).isTrue()
        assertThat(SharedToBot.isForeign("content", "0@com.sec.android.gallery3d.provider", own)).isTrue()
        // A path, or a file of this app, would be read with this app's own rights.
        assertThat(SharedToBot.isForeign("file", "", own)).isFalse()
        assertThat(SharedToBot.isForeign("content", "$own.fileprovider", own)).isFalse()
        assertThat(SharedToBot.isForeign("content", "0@$own.fileprovider", own)).isFalse()
        assertThat(SharedToBot.isForeign("content", null, own)).isFalse()
    }

    @Test
    fun `what is shared goes after what was typed`() {
        assertThat(SharedToBot.joined("", "https://example.com")).isEqualTo("https://example.com")
        assertThat(SharedToBot.joined("이거 봐 줘 ", "https://example.com")).isEqualTo("이거 봐 줘\n\nhttps://example.com")
    }

    @Test
    fun `a file is named once, taken out again, and read by its name`() {
        val plain = "@file:.hermes/up/a.pdf"
        val spaced = "@file:`.hermes/up/회의 자료.pdf`"
        val named = FileRefs.add("요약해 줘", listOf(plain, spaced))
        assertThat(named).isEqualTo("요약해 줘\n$plain\n$spaced")
        assertThat(FileRefs.add(named, listOf(plain, spaced))).isEqualTo(named)
        assertThat(FileRefs.strip(named)).isEqualTo("요약해 줘")
        assertThat(FileRefs.strip("@file:a 는 뭐야?")).isEqualTo("@file:a 는 뭐야?")
        assertThat(FileRefs.shown(named)).isEqualTo("요약해 줘\n\uD83D\uDCCE a.pdf\n\uD83D\uDCCE 회의 자료.pdf")
        assertThat(FileRefs.shown("파일 없음")).isEqualTo("파일 없음")
    }

    @Test
    fun `files of one question fit the socket together`() {
        val limit = AssistantImages.MAX_FILE_BYTES / 3 * 4
        assertThat(AssistantImages.fits(emptyList(), limit)).isTrue()
        assertThat(AssistantImages.fits(listOf(limit / 2), limit / 2)).isTrue()
        assertThat(AssistantImages.fits(listOf(limit), 1_000)).isFalse()
    }

    @Test
    fun `a file goes as the server asks for it and its answer says how to name it`() {
        val sent = org.json.JSONObject(AssistantProtocol.attachFile(7, "live-1", "QUJD", "application/pdf", "a.pdf", "nova"))
        assertThat(sent.getString("method")).isEqualTo("file.attach")
        val params = sent.getJSONObject("params")
        assertThat(params.getString("data_url")).isEqualTo("data:application/pdf;base64,QUJD")
        assertThat(params.getString("name")).isEqualTo("a.pdf")
        assertThat(params.getString("session_id")).isEqualTo("live-1")
        assertThat(params.getString("profile")).isEqualTo("nova")
    }
}
