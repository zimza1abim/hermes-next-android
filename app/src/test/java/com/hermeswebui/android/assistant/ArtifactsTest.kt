package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.webapp.HttpAnswer
import java.io.File
import java.util.concurrent.Executor
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArtifactsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun chat(id: String, at: Double, profile: String = "nova", kind: ChatKind = ChatKind.CHAT) = ChatRow(id, "제목 $id", null, at, profile = profile, kind = kind)
    private fun message(role: String, text: String, at: Int = 1_700_000_000, tool: String? = null) = JSONObject().put("role", role).put("content", text).put("timestamp", at).put("tool_name", tool)
    private fun find(vararg messages: JSONObject) = ArtifactFinder.find(JSONArray(messages.toList()), chat("c", 1.0)).map { it.kind to it.value }

    @Test
    fun `what a bot hands over is found, in every way it is written`() {
        assertThat(find(message("assistant", "완성했어요. MEDIA:/x/chart.png\n![그림](https://a.example/b/pic.webp) [보고서](#media:%2Fx%2F%EB%B3%B4%EA%B3%A0%20%EC%84%9C.pdf)\n자세히는 https://a.example/post/1.")))
            .containsExactly(ArtifactKind.IMAGE to "/x/chart.png", ArtifactKind.IMAGE to "https://a.example/b/pic.webp", ArtifactKind.FILE to "/x/보고 서.pdf", ArtifactKind.LINK to "https://a.example/post/1").inOrder()
    }

    @Test
    fun `a path counts only where it says it was made`() {
        assertThat(find(message("assistant", "I read /etc/app/config.json first.\nSaved to /x/a.csv\n/x/b.xlsx에 저장했어요"))).containsExactly(ArtifactKind.FILE to "/x/a.csv", ArtifactKind.FILE to "/x/b.xlsx").inOrder()
        assertThat(find(message("assistant", "wrote the summary\n/x/listed.pdf"))).isEmpty()
        assertThat(find(message("user", "MEDIA:/x/mine.png"))).isEmpty()
        assertThat(find(message("assistant", "서버는 http://localhost:3000 과 http://127.0.0.1:8080/a.html 에 떠요"))).isEmpty()
    }

    @Test
    fun `a tool's answer counts by what the tool does`() {
        assertThat(find(message("tool", """{"ok":true,"path":"/x/made.pdf","note":"/x/other.pdf"}""", tool = "write_file"))).containsExactly(ArtifactKind.FILE to "/x/made.pdf")
        assertThat(find(message("tool", """{"path":"/x/read.pdf"}""", tool = "read_file"))).isEmpty()
        assertThat(find(message("tool", """{"images":[{"url":"https://a.example/i.png"}],"source":"https://docs.example/x"}""", tool = "image_generate"))).containsExactly(ArtifactKind.IMAGE to "https://a.example/i.png")
        assertThat(find(message("tool", """{"output":"ls\n/x/seen.pdf\nExported /x/new.mp4","exit_code":0}""", tool = "terminal"))).containsExactly(ArtifactKind.FILE to "/x/new.mp4")
        assertThat(find(message("tool", """{"output":"Saved /home/me/.cache/pip/a.zip and downloading https://files.example/packages/ab/x-1.0.tar.gz"}""", tool = "terminal"))).isEmpty()
        // Cut off by the server, an answer is no JSON any more; a maker's paths still are.
        assertThat(find(message("tool", """{"saved_to":"/x/cut.png","log":"aaaa""", tool = "image_generate"))).containsExactly(ArtifactKind.IMAGE to "/x/cut.png")
    }

    @Test
    fun `a file made twice is the later one, and odd input finds nothing`() {
        val found = ArtifactFinder.find(JSONArray(listOf(message("assistant", "MEDIA:/x/a.png", 1_700_000_000), message("assistant", "MEDIA:/x/a.png", 1_700_000_500))), chat("c", 1.0))
        assertThat(found.single().at).isEqualTo(1_700_000_500_000)
        listOf("", "/", "MEDIA:", "MEDIA: ", "[]()", "http://", "https://[", "//", "~/", "저장 /", "![x](data:image/png;base64,AAAA)", "a".repeat(5000) + "/x").forEach { assertThat(find(message("assistant", it))).isEmpty() }
        assertThat(ArtifactFinder.name("https://www.example.com/")).isEqualTo("example.com")
        assertThat(ArtifactFinder.name("/x/y/z.tar.gz")).isEqualTo("z.tar.gz")
    }

    @Test
    fun `long texts are gone through quickly`() {
        val text = ("/aaa/bbb.ccc/ddd-eee (저장) [x](y) MEDIA " + "/a.b".repeat(40) + "\n").repeat(3_000)
        val from = System.nanoTime()
        ArtifactFinder.inText(text, made = true)
        assertThat((System.nanoTime() - from) / 1_000_000).isLessThan(3_000)
    }

    private class Http(val path: String, val done: (HttpAnswer) -> Unit) {
        fun messages(vararg rows: JSONObject, more: String? = null) =
            done(HttpAnswer(200, JSONObject().put("messages", JSONArray(rows.toList())).put("pagination", JSONObject().put("has_more", more != null).put("next_cursor", more))))
    }

    private val calls = mutableListOf<Http>()
    private val now = Executor { it.run() }
    private fun controller(file: File = File(folder.root, "a.json")) = ArtifactsController({ _, path, _, done -> calls += Http(path, done) }, { file }, now, now)

    @Test
    fun `chats are read one after another, newest first, and only again when something is new in them`() {
        val first = controller()
        first.refresh(listOf(chat("old", 1.0), chat("new", 2.0), chat("room", 9.0, kind = ChatKind.ROOM), chat("job", 9.0, kind = ChatKind.CRON)))
        assertThat(calls).hasSize(1)
        assertThat(calls.single().path).startsWith("/api/sessions/new/messages?")
        assertThat(calls.single().path).contains("&profile=nova")
        calls.last().messages(message("assistant", "MEDIA:/x/n.png"), more = "c1")
        assertThat(calls.last().path).contains("before_cursor=c1")
        calls.last().messages(message("assistant", "MEDIA:/x/m.png", 1_600_000_000))
        assertThat(first.view.value.rows.map { it.name }).containsExactly("n.png", "m.png").inOrder()
        calls.last().messages()
        assertThat(first.view.value.loading).isFalse()
        calls.clear()
        // Another time, from what was kept: only the chat that went on is read.
        val again = controller()
        again.refresh(listOf(chat("old", 5.0), chat("new", 2.0)))
        assertThat(again.view.value.rows.map { it.name }).containsExactly("n.png", "m.png").inOrder()
        assertThat(calls.single().path).startsWith("/api/sessions/old/")
    }

    @Test
    fun `leaving the page stops the reading, and one bot's look does not forget the others`() {
        val made = controller()
        val all = listOf(chat("a", 3.0), chat("b", 2.0, profile = "atlas"))
        made.refresh(all)
        calls.last().messages(message("assistant", "MEDIA:/x/a.png"))
        made.stop()
        calls.last().messages(message("assistant", "MEDIA:/x/b.png"))
        assertThat(made.view.value.rows.map { it.name }).containsExactly("a.png")
        assertThat(made.view.value.loading).isFalse()
        calls.clear()
        made.refresh(all, only = "atlas")
        assertThat(calls.single().path).startsWith("/api/sessions/b/")
        calls.last().messages(message("assistant", "MEDIA:/x/b.png"))
        assertThat(made.view.value.rows.map { it.name }).containsExactly("a.png", "b.png")
    }

    @Test
    fun `a chat that cannot be read does not stop the others`() {
        val made = controller()
        made.refresh(listOf(chat("a", 3.0), chat("b", 2.0)))
        calls.last().done(HttpAnswer(500, null))
        calls.last().messages(message("assistant", "MEDIA:/x/b.png"))
        assertThat(made.view.value.failed).isFalse()
        assertThat(made.view.value.rows).hasSize(1)
        // It is tried again the next time.
        calls.clear()
        made.refresh(listOf(chat("a", 3.0), chat("b", 2.0)))
        assertThat(calls.single().path).startsWith("/api/sessions/a/")
        calls.last().done(HttpAnswer(0, null))
        assertThat(made.view.value.failed).isTrue()
    }

    @Test
    fun `a file that was cut off is as good as none`() {
        val file = File(folder.root, "a.json").apply { writeText("{\"v\":1,\"chats\":[{") }
        val made = controller(file)
        made.refresh(listOf(chat("a", 3.0)))
        assertThat(calls).hasSize(1)
    }

    @Test
    fun `a chat read in part is shown as far as it was read, and read again the next time`() {
        val made = controller()
        made.refresh(listOf(chat("a", 3.0)))
        calls.last().messages(message("assistant", "MEDIA:/x/new.png"), more = "c1")
        calls.last().done(HttpAnswer(500, null))
        assertThat(made.view.value.rows.map { it.name }).containsExactly("new.png")
        calls.clear()
        // Nothing was written in the chat since, and still it is not taken for whole, also in another run of the app.
        val again = controller()
        again.refresh(listOf(chat("a", 3.0)))
        calls.single().messages(message("assistant", "MEDIA:/x/new.png"), more = "c1")
        calls.last().messages(message("assistant", "MEDIA:/x/older.png", 1_600_000_000))
        assertThat(again.view.value.rows.map { it.name }).containsExactly("new.png", "older.png")
        calls.clear()
        controller().refresh(listOf(chat("a", 3.0)))
        assertThat(calls).isEmpty()
    }

    @Test
    fun `what was found on one server is not shown for another`() {
        var place = File(folder.root, "one.json")
        val made = ArtifactsController({ _, path, _, done -> calls += Http(path, done) }, { place }, now, now)
        made.refresh(listOf(chat("a", 3.0)))
        calls.last().messages(message("assistant", "MEDIA:/x/a.png"))
        place = File(folder.root, "two.json")
        made.refresh(emptyList())
        assertThat(made.view.value.rows).isEmpty()
        place = File(folder.root, "one.json")
        made.refresh(emptyList())
        assertThat(made.view.value.rows.map { it.name }).containsExactly("a.png")
    }
}
