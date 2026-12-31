package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AssistantMediaTest {
    private fun check(text: String, wantText: String, vararg wantSources: String) {
        val result = AssistantMedia.extract(text)
        assertThat(result.text).isEqualTo(wantText)
        assertThat(result.sources).containsExactlyElementsIn(wantSources.toList()).inOrder()
    }

    @Test
    fun `a photo the user sent is taken out of the words`() {
        check("이거 뭐야?\n@image:/Users/x/.hermes/images/a b.png", "이거 뭐야?", "/Users/x/.hermes/images/a b.png")
        check("@image:`/tmp/q.jpg`\n[screenshot]\n설명", "설명", "/tmp/q.jpg")
    }

    @Test
    fun `Markdown images, delivered image files and inline data become pictures`() {
        val data = "data:image/png;base64," + "A".repeat(80)
        check("여기 그림:\n\n![고양이](https://fal.media/x.png)\n\n끝", "여기 그림:\n\n끝", "https://fal.media/x.png")
        check("만들었어요 MEDIA:/Users/x/.hermes/cache/out.webp", "만들었어요", "/Users/x/.hermes/cache/out.webp")
        check("사진\n$data", "사진", data)
        check("![]($data)", "", data)
        check("@image:/a.png\n![](/a.png)", "", "/a.png")
    }

    @Test
    fun `text without images stays as it is`() {
        check("그냥 글", "그냥 글")
        listOf("MEDIA:", "MEDIA: ...", "MEDIA:<path>", "형식은 MEDIA:경로 예요", "```\nMEDIA:/tmp/a.css\n\nMEDIA:/tmp/b.css\n```").forEach {
            assertThat(AssistantMedia.extract(it)).isEqualTo(AssistantMedia.Extraction(it, emptyList()))
            assertThat(AssistantMedia.IncrementalExtractor().extract(it)).isEqualTo(AssistantMedia.Extraction(it, emptyList()))
        }
    }

    private fun file(text: String, wantText: String, vararg want: String) {
        val result = AssistantMedia.extract(text)
        assertThat(result.files).containsExactlyElementsIn(want.toList()).inOrder()
        assertThat(result.text).isEqualTo(wantText)
    }

    @Test
    fun `a delivered file of any kind is taken out of the words to be downloaded`() {
        file("전체 파일이야.\n\nMEDIA:/Users/x/.hermes/work/userstyle.full.css\nMEDIA:/Users/x/.hermes/work/userchrome.full.css", "전체 파일이야.",
            "/Users/x/.hermes/work/userstyle.full.css", "/Users/x/.hermes/work/userchrome.full.css")
        listOf("a.7z", "a.tar.gz", "앱.apk", "Makefile", ".env", "x.unknown9").forEach { file("MEDIA:/tmp/$it", "", "/tmp/$it") }
        file("그림 MEDIA:/tmp/a.png 하고 MEDIA:/tmp/b.zip", "그림  하고", "/tmp/b.zip")
        assertThat(AssistantMedia.extract("MEDIA:/tmp/a.png MEDIA:/tmp/b.zip").sources).containsExactly("/tmp/a.png")
    }

    @Test
    fun `a path ends where the official app ends it`() {
        file("열어 봐 MEDIA:/tmp/a.pdf.", "열어 봐 .", "/tmp/a.pdf")
        file("MEDIA:/tmp/My report v1.2.pdf", "", "/tmp/My report v1.2.pdf")
        file("MEDIA:'/tmp/stop!.md'", "", "/tmp/stop!.md")
        file("MEDIA: \"/tmp/a b/noending\" 봐", "봐", "/tmp/a b/noending")
        file("`MEDIA:/tmp/a.css`", "", "/tmp/a.css")
        // Korean goes on without a space.
        file("MEDIA:/tmp/보고서.pdf에 저장했어요", "에 저장했어요", "/tmp/보고서.pdf")
        file("MEDIA:/tmp/a.css 다음은 /tmp/b.pdf", "다음은 /tmp/b.pdf", "/tmp/a.css")
        file("MEDIA:reports/a.csv", "", "reports/a.csv")
    }

    @Test
    fun `a file whose path is still being written is not shown yet`() {
        assertThat(AssistantMedia.withoutOpenTag("여기\nMEDIA:/tmp/user")).isEqualTo("여기\n")
        assertThat(AssistantMedia.withoutOpenTag("여기 MEDIA:")).isEqualTo("여기 ")
        listOf("여기\nMEDIA:/tmp/a.css\n", "MEDIA:/tmp/a.css 봐", "그냥 글").forEach { assertThat(AssistantMedia.withoutOpenTag(it)).isEqualTo(it) }
    }

    @Test
    fun `reading an answer as it grows finds the same files as reading it whole`() {
        val whole = "하나\n\nMEDIA:/tmp/a.css\n\n```\nMEDIA:/tmp/no.css\n\nMEDIA:/tmp/no2.css\n```\n\n둘 ![x](/tmp/p.png)\n\nMEDIA:/tmp/b.zip\n끝"
        val growing = AssistantMedia.IncrementalExtractor()
        // The end of a line may keep a space there that the whole text loses.
        fun of(read: AssistantMedia.Extraction) = read.copy(text = read.text.lines().joinToString("\n") { it.trimEnd() }.trim())
        for (end in 1..whole.length) assertThat(of(growing.extract(whole.take(end)))).isEqualTo(of(AssistantMedia.extract(whole.take(end))))
        assertThat(growing.extract(whole).files).containsExactly("/tmp/a.css", "/tmp/b.zip").inOrder()
    }

    @Test
    fun `a link to a file of the Hermes machine is a file, any other is not`() {
        mapOf("/tmp/a%20b.pdf" to "/tmp/a b.pdf", "~/out/x" to "~/out/x", "file:///tmp/a.css" to "/tmp/a.css", "#media:%2Ftmp%2Fa.7z" to "/tmp/a.7z", "reports/a.csv" to "reports/a.csv")
            .forEach { (url, file) -> assertThat(AssistantMedia.linkedFile(url)).isEqualTo(file) }
        listOf("https://a.com/x.pdf", "javascript:alert(1)", "intent://x#Intent;end", "content://x/a.pdf", "//host/a.pdf", "#section", "mailto:a@b.co", "file://").forEach { assertThat(AssistantMedia.linkedFile(it)).isNull() }
    }

    @Test
    fun `in a list or an alert a file is told by its name`() {
        assertThat(AssistantMedia.named("다 됐어!\nMEDIA:/home/bot/out/보고서.pdf")).isEqualTo("다 됐어! 보고서.pdf")
        assertThat(AssistantMedia.named("MEDIA:/tmp/a.png\nMEDIA:/tmp/b.zip")).isEqualTo("a.png, b.zip")
        assertThat(AssistantMedia.named("파일은 없어")).isEqualTo("파일은 없어")
    }

    @Test
    fun `a page meant for the Desktop's chat is a file here`() {
        val found = AssistantMedia.extract("만들었어\n::preview{file=\"out/chart.html\"}\n봐 줘")
        assertThat(found.files).containsExactly("out/chart.html")
        assertThat(found.text).isEqualTo("만들었어\n\n봐 줘")
        assertThat(AssistantMedia.extract("```\n::preview{file=\"a.html\"}\n```").files).isEmpty()
    }

    @Test
    fun `a file is saved under its own name`() {
        assertThat(AssistantMedia.fileName("/tmp/a%20b.pdf")).isEqualTo("a b.pdf")
        assertThat(AssistantMedia.fileName("C:\\out\\a.zip")).isEqualTo("a.zip")
        assertThat(AssistantMedia.fileName("/tmp/100%.txt")).isEqualTo("100%.txt")
    }
}
