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

    /** A question with two links as the server keeps it, with the pages it read. */
    private val kept = "document:\n@url:`https://example.com/docs/guide/skills/optional/page-one`\n@url:`https://github.com/someone/some-workflow/blob/master/README.en.md`\n\n" +
        "--- Attached Context ---\n\n🌐 @url:`https://example.com/docs/guide/skills/optional/page-one` (3897 tokens)\n# A page\n아주 긴 본문\n\n🌐 @url:`https://github.com/someone/some-workflow/blob/master/README.en.md` (3523 tokens)\n# README"

    @Test
    fun `what the server read for a question is not part of the question`() {
        assertThat(FileRefs.shown(kept)).isEqualTo("document:\nhttps://example.com/docs/guide/skills/optional/page-one\nhttps://github.com/someone/some-workflow/blob/master/README.en.md")
        assertThat(FileRefs.shown("@file:a.py 봐 줘\n\n--- Attached Context ---\n\n📄 @file:a.py (12 tokens)\n```python\nx\n```")).isEqualTo("\uD83D\uDCCE a.py 봐 줘")
        assertThat(FileRefs.shown("@folder:src/app/ 정리해 줘\n\n--- Context Warnings ---\n- @folder:src/app/: folder not found")).isEqualTo("\uD83D\uDCC1 app 정리해 줘")
        assertThat(FileRefs.shown("이거 @url:https://a.com/x, 어때?")).isEqualTo("이거 https://a.com/x, 어때?")
    }

    @Test
    fun `a line that only looks like the server's stays with the one who wrote it`() {
        listOf("--- Attached Context ---\n이건 내가 쓴 글", "설명:\n--- Attached Context ---\n\n🌐 이모지 (진짜)\n끝", "@url:https://a.com\n--- Attached Context ---\n그냥 글").forEach {
            assertThat(FileRefs.typed(it)).isEqualTo(it)
        }
    }

    @Test
    fun `a question is known again in what the server kept of it`() {
        val sent = kept.substringBefore("\n\n---")
        assertThat(FileRefs.same(kept, sent)).isTrue()
        assertThat(FileRefs.same("요약해 줘\n@file:a.pdf\n\n--- Attached Context ---\n\n📎 a.pdf (application/pdf) — not inlined", "요약해 줘\n@file:/srv/uploads/a.pdf")).isTrue()
        assertThat(FileRefs.same(kept, "다른 질문")).isFalse()
    }
}
