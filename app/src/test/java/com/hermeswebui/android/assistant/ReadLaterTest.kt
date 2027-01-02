package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.webapp.HttpAnswer
import java.net.URLDecoder
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class ReadLaterTest {
    private val day = LocalDate.of(2027, 1, 1)

    @Test
    fun `a new file says what was saved and is read back the same`() {
        val file = ReadNote.fresh("그가 \"말\"했다\\ : 첫째\n줄", "https://a.example/x?y=1", day)
        val item = ReadNote.of("/n/글.md", file)
        assertThat(item).isEqualTo(ReadItem("/n/글.md", "그가 \"말\"했다\\ : 첫째 줄", "https://a.example/x?y=1", null, "2027-01-01", read = false, minutes = null, text = ""))
        assertThat(item.host).isEqualTo("a.example")
    }

    @Test
    fun `an old note with other names and lists in it is read too`() {
        val item = ReadNote.of("/n/a.md", "---\ntitle: '그''s'\nsource: \"https://m.b.example/1\"\nauthor:\n  - \"[[누구: 나]]\"\npublished:\ncreated: 2025-01-02\ndescription: \"짧게\"\ntags:\n  - \"clippings\"\n---\n" + "가".repeat(1_200))
        assertThat(item.copy(text = null)).isEqualTo(ReadItem("/n/a.md", "그's", "https://m.b.example/1", "짧게", "2025-01-02", read = false, minutes = 2))
        assertThat(item.host).isEqualTo("b.example")
        // No such lines at all, a rule in the text, and an address that is none.
        assertThat(ReadNote.of("/n/메모 하나.md", "그냥 글\n---\n더").let { it.title to it.text }).isEqualTo("메모 하나" to "그냥 글\n---\n더")
        assertThat(ReadNote.of("/n/a.md", "---\nsource: javascript:alert(1)\n---\n").source).isNull()
    }

    @Test
    fun `marking a file changes that one line and nothing else`() {
        val file = "---\r\ntitle: \"a\"\r\nread: false\r\n---\r\n본문 read: false\r\n\r\n끝  "
        assertThat(ReadNote.marked(file, true)).isEqualTo(file.replaceFirst("read: false", "read: true"))
        assertThat(ReadNote.marked(ReadNote.marked(file, true), false)).isEqualTo(file)
        assertThat(ReadNote.marked("---\ntitle: a\n---\n본문", true)).isEqualTo("---\ntitle: a\nread: true\n---\n본문")
        assertThat(ReadNote.marked("본문\n---\n더", true)).isEqualTo("---\nread: true\n---\n본문\n---\n더")
    }

    @Test
    fun `a link is found in what other apps share`() {
        assertThat(ReadNote.linkIn("집에서 키우는 허브\nhttps://a.example/b.")).isEqualTo("https://a.example/b" to "집에서 키우는 허브")
        assertThat(ReadNote.linkIn("https://a.example/b")).isEqualTo("https://a.example/b" to null)
        assertThat(ReadNote.linkIn("링크가 없는 글")).isNull()
        assertThat(ReadNote.titleOf("https://www.a.example/news/123")).isEqualTo("a.example 123")
    }

    @Test
    fun `a file name has nothing a folder would choke on and takes nobody's place`() {
        assertThat(ReadNote.fileName("왜? a/b: \"c\" [[d]] #e", emptySet())).isEqualTo("왜 a b c d e.md")
        assertThat(ReadNote.fileName("글", setOf("글.md", "글 2.MD"))).isEqualTo("글 3.md")
        assertThat(ReadNote.fileName("../..", emptySet())).doesNotContain("/")
        assertThat(ReadNote.fileName("???", emptySet())).isEqualTo("읽을거리.md")
        assertThat(ReadNote.fileName("가".repeat(200), emptySet())).hasLength(63)
    }

    /** A folder that exists nowhere, behind the server's file calls. */
    private class Folder(vararg files: Pair<String, String>) {
        val files = linkedMapOf(*files)
        var broken = false
        val asked = mutableListOf<Pair<String, JSONObject>>()
        var refuses = false
        /** The chats the server has open, as `session.active_list` tells them; null is no answer. */
        var live: String? = """{"sessions":[{"id":"s1","status":"working"}]}"""
        val kept = mutableMapOf<String, String>()
        var time = 1_000L

        fun http(method: String, path: String, body: JSONObject?, done: (HttpAnswer) -> Unit) {
            val at = URLDecoder.decode(path.substringAfter("path=", ""), "UTF-8")
            done(when {
                broken -> HttpAnswer(0, null)
                path.startsWith("/api/fs/list") -> HttpAnswer(200, JSONObject().put("entries", JSONArray(files.keys.map { JSONObject().put("name", it.substringAfterLast('/')).put("path", it).put("isDirectory", it.endsWith("방")) })))
                path.startsWith("/api/fs/read-text") -> files[at]?.let { HttpAnswer(200, JSONObject().put("text", it).put("truncated", it.startsWith("LONG")).put("binary", false)) } ?: HttpAnswer(404, null)
                method == "POST" -> HttpAnswer(200, JSONObject()).also { files[body!!.getString("path")] = body.getString("content") }
                else -> error(path)
            })
        }

        fun controller() = ReadLaterController(
            ::http, { method, params, done -> if (method == "session.active_list") done(live?.let { AssistantFrame.Reply(1, result = JSONObject(it)) }) else { asked += method to params; done(if (refuses) AssistantFrame.Reply(1, errorCode = 5) else AssistantFrame.Reply(1, result = JSONObject("""{"session_id":"s1"}"""))) } },
            object : ReadLaterStore {
                override fun get(name: String) = kept[name]
                override fun put(name: String, value: String?) { if (value == null) kept.remove(name) else kept[name] = value }
            }, { time }, { LocalDate.of(2027, 1, 1) },
        )
    }

    @Test
    fun `a saved link is a file at once and a bot is given it`() {
        val folder = Folder("/n/방" to "", "/n/.숨김.md" to "", "/n/책.pdf" to "", "/n/그림.png" to "")
        val reading = folder.controller()
        reading.save("https://a.example/b", "허브")
        // Without a folder it waits.
        assertThat(folder.files).hasSize(4)
        reading.pick("/n/")
        assertThat(folder.files["/n/허브.md"]).contains("source: \"https://a.example/b\"")
        assertThat(reading.view.value.items.map { it.path }).containsExactly("/n/허브.md", "/n/책.pdf")
        assertThat(folder.asked.map { it.first }).containsExactly("session.create", "prompt.submit").inOrder()
        assertThat(folder.asked[0].second.getBoolean("hidden")).isTrue()
        assertThat(folder.asked[1].second.getString("text")).contains("파일: /n/허브.md")
        assertThat(reading.view.value.asked).containsExactly("/n/허브.md")
        // The same link again makes no second file.
        reading.save("https://a.example/b", "다른 제목")
        assertThat(folder.files).hasSize(5)
        // Done once the file was filled in, also for an app that was started anew.
        folder.files["/n/허브.md"] = "---\ntitle: \"허브\"\nsource: \"https://a.example/b\"\nsaved: 2027-01-01\nread: false\nsummary: \"물을 적게 준다\"\nminutes: 6\n---\n## 핵심\n- 물"
        val again = folder.controller()
        assertThat(again.view.value.asked).containsExactly("/n/허브.md")
        again.lookAgain()
        assertThat(again.view.value.asked).isEmpty()
        assertThat(again.view.value.items.first().summary).isEqualTo("물을 적게 준다")
    }

    @Test
    fun `an older server's chat is asked by its open name and followed by the one it is kept under`() {
        val kept = mutableMapOf<String, String>()
        val asked = mutableListOf<String>()
        val files = mutableMapOf<String, String>()
        var time = 1_000L
        val reading = ReadLaterController(
            { method, path, body, done ->
                if (method == "POST") files[body!!.getString("path")] = body.getString("content")
                val at = URLDecoder.decode(path.substringAfter("path=", ""), "UTF-8")
                done(HttpAnswer(200, if (path.startsWith("/api/fs/list")) JSONObject().put("entries", JSONArray(files.keys.map { JSONObject().put("name", it.substringAfterLast('/')).put("path", it) })) else JSONObject().put("text", files[at].orEmpty())))
            },
            { method, params, done ->
                when (method) {
                    "session.create" -> done(AssistantFrame.Reply(1, sessionId = "live", storedId = "kept"))
                    "prompt.submit" -> { asked += params.getString("session_id"); done(AssistantFrame.Reply(1)) }
                    else -> done(AssistantFrame.Reply(1, result = JSONObject("""{"sessions":[{"id":"live-2","session_key":"kept","status":"working"}]}""")))
                }
            },
            object : ReadLaterStore {
                override fun get(name: String) = kept[name]
                override fun put(name: String, value: String?) { if (value == null) kept.remove(name) else kept[name] = value }
            }, { time }, { LocalDate.of(2027, 1, 1) },
        )
        reading.pick("/n")
        reading.save("https://a.example/1", "하나")
        assertThat(asked).containsExactly("live")
        // Long after, the bot is still at it there, though the chat was opened anew and has another open name: it is waited for.
        time += ReadLaterController.A_TURN_MS + 1
        reading.lookAgain()
        assertThat(reading.view.value.asked).hasSize(1)
    }

    @Test
    fun `a bot that is not wanted, refuses or never answers leaves the link kept`() {
        val folder = Folder()
        val reading = folder.controller()
        reading.pick("/n")
        reading.setSums(false)
        reading.save("https://a.example/1", "하나")
        assertThat(folder.asked).isEmpty()
        folder.refuses = true
        reading.ask(reading.view.value.items.single())
        assertThat(reading.view.value.asked).isEmpty()
        assertThat(folder.files).hasSize(1)
        folder.refuses = false
        reading.ask(reading.view.value.items.single())
        folder.time += ReadLaterController.PATIENCE_MS
        reading.refresh()
        assertThat(reading.view.value.asked).isEmpty()
    }

    @Test
    fun `a bot that is done without having filled it in is not waited for`() {
        val folder = Folder()
        val reading = folder.controller()
        reading.pick("/n")
        reading.save("https://a.example/1", "하나")
        folder.time += ReadLaterController.A_TURN_MS + 1
        reading.lookAgain()
        folder.live = null
        reading.lookAgain()
        assertThat(reading.view.value.asked).hasSize(1)
        folder.live = """{"sessions":[{"id":"s1","status":"idle"}]}"""
        reading.lookAgain()
        assertThat(reading.view.value.asked).isEmpty()
        assertThat(reading.view.value.undone).containsExactly("/n/하나.md")
        // It can be asked again at once.
        reading.ask(reading.view.value.items.single())
        assertThat(reading.view.value.undone).isEmpty()
        assertThat(reading.view.value.asked).hasSize(1)
    }

    @Test
    fun `summed up again it waits for another summary than the one there was`() {
        val note = { text: String -> "---\nsource: \"https://a.example/1\"\nsummary: \"$text\"\n---\n" }
        val folder = Folder("/n/a.md" to note("옛날"))
        val reading = folder.controller()
        reading.pick("/n")
        reading.ask(reading.view.value.items.single())
        reading.lookAgain()
        assertThat(reading.view.value.asked).containsExactly("/n/a.md")
        folder.files["/n/a.md"] = note("새로")
        reading.lookAgain()
        assertThat(reading.view.value.asked).isEmpty()
    }

    @Test
    fun `what the user has read stays as it was when the bot says otherwise`() {
        val done = { read: Boolean -> "---\nsource: \"https://a.example/1\"\nread: $read\nsummary: \"새로\"\n---\n글" }
        val folder = Folder("/n/a.md" to "---\nsource: \"https://a.example/1\"\nread: false\n---\n")
        val reading = folder.controller()
        reading.pick("/n")
        reading.ask(reading.view.value.items.single())
        folder.files["/n/a.md"] = done(true)
        reading.lookAgain()
        assertThat(reading.view.value.items.single().read).isFalse()
        assertThat(folder.files["/n/a.md"]).isEqualTo(done(false))
        // Once nobody waits for a bot, the file is right: it may have been read in Obsidian.
        folder.files["/n/a.md"] = done(true)
        reading.refresh()
        assertThat(reading.view.value.items.single().read).isTrue()
    }

    @Test
    fun `read is written in the file, and taken back when it could not be`() {
        val folder = Folder("/n/a.md" to "---\ntitle: a\nread: false\n---\n본문", "/n/b.md" to "LONG")
        val reading = folder.controller()
        reading.pick("/n")
        fun item(path: String) = reading.view.value.items.first { it.path == path }
        reading.setRead(item("/n/a.md"), true)
        assertThat(folder.files["/n/a.md"]).isEqualTo("---\ntitle: a\nread: true\n---\n본문")
        // Only part of it was read, so writing it back would cut it.
        reading.setRead(item("/n/b.md"), true)
        assertThat(folder.files["/n/b.md"]).isEqualTo("LONG")
        assertThat(item("/n/b.md").read).isFalse()
        folder.broken = true
        reading.setRead(item("/n/a.md"), false)
        assertThat(item("/n/a.md").read).isTrue()
        reading.refresh()
        assertThat(reading.view.value.failed).isTrue()
        assertThat(reading.view.value.items).hasSize(2)
    }

    @Test
    fun `another folder starts empty and another server with its own`() {
        val folder = Folder("/n/a.md" to "본문")
        val reading = folder.controller()
        reading.pick("/n")
        folder.files.clear()
        reading.pick("/m")
        assertThat(reading.view.value.items).isEmpty()
        folder.kept.clear()
        reading.serverMayHaveChanged()
        assertThat(reading.view.value.folder).isNull()
    }
}
