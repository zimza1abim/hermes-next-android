package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.webapp.HttpAnswer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class DiscoverTest {
    private val fence = "```"

    @Test
    fun `a plan is read from its block, or from the list in the words`() {
        assertThat(DiscoverTalk.plan("태양광을 알아볼게요.\n\n${fence}hermes-plan\n{\"steps\":[\"설치비\",\" **지원금** \",\"\",\"동의\"]}\n$fence")).containsExactly("설치비", "지원금", "동의").inOrder()
        assertThat(DiscoverTalk.plan("이렇게 할게요.\n1. 설치비 확인\n2) 지원금\n- 아파트 동의")).containsExactly("설치비 확인", "지원금", "아파트 동의").inOrder()
        assertThat(DiscoverTalk.plan("잘 모르겠어요.")).isEmpty()
    }

    private val empty = Discovery("i", "c", "nova", "질문", DiscoverKind.EXPLAIN, listOf(DiscoverPlace.WEB), DiscoverStage.SEARCHING, 0)

    @Test
    fun `what was found is taken apart, and what is only for the app is not shown`() {
        val text = "## 값\n싸졌어요. [1] 지역마다 달라요 [2][9]\n\n${fence}hermes-discover\n말: {\"conclusion\":\"달 만해요\",\"sources\":[{\"n\":2,\"title\":\"공고\",\"url\":\"https://b.example/x\"},{\"n\":1,\"url\":\"https://www.a.example\"},{\"n\":3,\"title\":\"나쁜 것\",\"url\":\"javascript:alert(1)\"}]}\n$fence"
        val found = DiscoverTalk.result(empty, text)
        assertThat(found.conclusion).isEqualTo("달 만해요")
        assertThat(found.body).isEqualTo("## 값\n싸졌어요. [1] 지역마다 달라요 [2][9]")
        assertThat(found.sources).containsExactly(DiscoverSource(1, "https://www.a.example", "https://www.a.example"), DiscoverSource(2, "공고", "https://b.example/x")).inOrder()
        assertThat(DiscoverTalk.linked("값 [1], 표[2]. `a[1]` [글](x) [7]", found.sources)).contains("값 [1](https://www.a.example)")
        assertThat(DiscoverTalk.linked("$fence\na [1]\n$fence\n[7]", found.sources)).isEqualTo("$fence\na [1]\n$fence\n[7]")
        // As models also write them: side by side, and two in one pair of brackets.
        val two = listOf(DiscoverSource(1, "a", "https://a.example"), DiscoverSource(4, "d", "https://d.example"))
        val both = "값 [1](https://a.example) [4](https://d.example)."
        assertThat(DiscoverTalk.linked("값 [1][4].", two)).isEqualTo(both)
        assertThat(DiscoverTalk.linked("값 [1, 4].", two)).isEqualTo(both)
        assertThat(DiscoverTalk.linked("값 [1][9], [8][9]", two)).isEqualTo("값 [1](https://a.example) [9], [8][9]")
        // Still being written: what has come of the block is not shown either.
        assertThat(DiscoverTalk.shown("글\n\n${fence}hermes-discover\n{\"concl")).isEqualTo("글")
        assertThat(DiscoverTalk.shown("글\n${fence}json\n{}\n$fence")).contains("json")
        val plain = DiscoverTalk.result(empty, "블록 없이 끝난 글")
        assertThat(plain.body to plain.sources).isEqualTo("블록 없이 끝난 글" to emptyList<DiscoverSource>())
    }

    @Test
    fun `what the app adds to a question is for the bot alone`() {
        listOf(DiscoverTalk.planFor("태양광?", DiscoverKind.CHECK, DiscoverPlace.entries), DiscoverTalk.changeFor("태양광?")).forEach { assertThat(FileRefs.shown(it)).isEqualTo("태양광?") }
        assertThat(FileRefs.shown(ReadNote.request("/n/a.md", "https://a.example"))).isEqualTo("이 글을 정리해 주세요.\nhttps://a.example")
        assertThat(DiscoverTalk.goFor(DiscoverKind.COMPARE, listOf(DiscoverPlace.WEB, DiscoverPlace.X))).contains("x_search")
    }

    private fun row(role: String, content: String?, vararg calls: Pair<String, String>) = JSONObject().put("role", role).put("content", content ?: JSONObject.NULL).apply {
        if (calls.isNotEmpty()) put("tool_calls", JSONArray(calls.map { (name, args) -> JSONObject().put("function", JSONObject().put("name", name).put("arguments", args)) }))
    }

    @Test
    fun `how far a bot is, is read from what it did since it was asked`() {
        val rows = JSONArray().put(row("user", "계획")).put(row("assistant", "계획이에요")).put(row("user", "시작"))
        assertThat(DiscoverTalk.progress(rows, 2)!!.let { it.answer to it.heard }).isEqualTo(null to true)
        assertThat(DiscoverTalk.progress(rows, 3)!!.heard).isFalse()
        rows.put(row("assistant", "찾아볼게요", "web_search" to "{\"query\":\"베란다 태양광\"}")).put(row("tool", "{}")).put(row("assistant", null, "web_extract" to "{\"urls\":[\"https://www.a.example/1\",\"https://b.example\"]}"))
        val busy = DiscoverTalk.progress(rows, 2)!!
        assertThat(busy.answer).isNull()
        assertThat(busy.looked).containsExactly("b.example", "a.example", "베란다 태양광").inOrder()
        assertThat(busy.count).isEqualTo(3)
        rows.put(row("tool", "{}")).put(row("assistant", "다 찾았어요"))
        assertThat(DiscoverTalk.progress(rows, 2)!!.answer).isEqualTo("다 찾았어요")
    }

    @Test
    fun `a bot looks only where it can`() {
        fun on(name: String, note: String? = null) = BotSwitch(name, name, null, true, note)
        assertThat(DiscoverPlace.of(null, null)).containsExactly(DiscoverPlace.WEB)
        assertThat(DiscoverPlace.of(listOf(on("arxiv"), on("korean-community-research").copy(on = false), on("youtube-content")), listOf(on("x_search", "설정 필요")))).containsExactly(DiscoverPlace.WEB, DiscoverPlace.PAPERS, DiscoverPlace.VIDEO).inOrder()
        assertThat(DiscoverPlace.of(listOf(on("korean-community-research")), listOf(on("x_search")))).containsExactly(DiscoverPlace.WEB, DiscoverPlace.COMMUNITY, DiscoverPlace.X).inOrder()
        // Each browser stands for itself: a bot has the one, the other or both.
        assertThat(DiscoverPlace.of(listOf(on("aside-browser")), null)).containsExactly(DiscoverPlace.WEB, DiscoverPlace.BROWSER).inOrder()
        assertThat(DiscoverPlace.of(listOf(on("ego-browser"), on("aside-browser").copy(on = false)), null)).containsExactly(DiscoverPlace.WEB, DiscoverPlace.EGO).inOrder()
        assertThat(DiscoverPlace.of(listOf(on("ego-browser"), on("aside-browser")), null)).containsExactly(DiscoverPlace.WEB, DiscoverPlace.BROWSER, DiscoverPlace.EGO).inOrder()
        val asked = DiscoverTalk.goFor(DiscoverKind.EXPLAIN, listOf(DiscoverPlace.EGO))
        assertThat(asked).contains("ego-browser")
        assertThat(asked).contains("읽기만")
        assertThat(asked).doesNotContain("Aside")
    }

    /** A server with one chat in it. */
    private class Server {
        val calls = mutableListOf<Pair<String, JSONObject>>()
        val messages = JSONArray()
        var status = "working"
        var refuses = false
        val kept = mutableMapOf<String, String>()
        var time = 1_000L
        fun controller() = DiscoverController(
            { _, _, _, done -> done(HttpAnswer(200, JSONObject().put("messages", messages))) },
            { method, params, done ->
                if (method != "session.active_list") calls += method to params
                when {
                    refuses -> done(AssistantFrame.Reply(1, errorCode = 1))
                    method == "session.active_list" -> done(AssistantFrame.Reply(1, result = JSONObject("""{"sessions":[{"id":"c1","status":"$status"}]}""")))
                    method == "prompt.submit" -> { messages.put(JSONObject().put("role", "user").put("content", params.getString("text"))); done(AssistantFrame.Reply(1)) }
                    method == "session.resume" -> done(AssistantFrame.Reply(1, generation = 4))
                    else -> done(AssistantFrame.Reply(1, sessionId = "c1", result = JSONObject()))
                }
            },
            object : ReadLaterStore {
                override fun get(name: String) = kept[name]
                override fun put(name: String, value: String?) { if (value == null) kept.remove(name) else kept[name] = value }
            }, { time },
        )
        fun says(text: String) { messages.put(JSONObject().put("role", "assistant").put("content", text)) }
    }

    @Test
    fun `a question goes from its plan over a yes to what was found, also in an app that was started anew`() {
        val server = Server()
        val first = server.controller()
        first.start("태양광?", DiscoverKind.EXPLAIN, listOf(DiscoverPlace.WEB), "nova")
        assertThat(server.calls.map { it.first }).containsExactly("session.create", "prompt.submit").inOrder()
        assertThat(server.calls[0].second.getBoolean("hidden")).isTrue()
        first.look()
        assertThat(first.view.value.items.single().stage).isEqualTo(DiscoverStage.PLANNING)
        server.says("1. 값\n2. 지원금")
        val app = server.controller()
        app.look()
        val planned = app.view.value.items.single()
        assertThat(planned.stage to planned.plan).isEqualTo(DiscoverStage.PLANNED to listOf("값", "지원금"))
        assertThat(planned.seen).isFalse()
        app.revise(planned.id, "동의도")
        // The plan there was is no answer to the wish.
        app.look()
        assertThat(app.view.value.items.single().stage).isEqualTo(DiscoverStage.PLANNING)
        server.says("- 값\n- 지원금\n- 동의")
        app.look()
        app.approve(planned.id)
        server.says("글 [1]\n${fence}hermes-discover\n{\"conclusion\":\"달 만해요\",\"sources\":[{\"n\":1,\"title\":\"가\",\"url\":\"https://a.example\"}]}\n$fence")
        app.look()
        val done = server.controller().view.value.items.single()
        assertThat(done.stage).isEqualTo(DiscoverStage.DONE)
        assertThat(done.conclusion to done.sources.size).isEqualTo("달 만해요" to 1)
        assertThat(done).isEqualTo(app.view.value.items.single())
        assertThat(server.calls.count { it.first == "prompt.submit" }).isEqualTo(3)
    }

    /** A server from before one owner kept the chats: open, a chat has another name than the one it is kept under. */
    @Test
    fun `an older server is asked by the name its chat has while it is open`() {
        val open = mutableSetOf<String>()
        val said = mutableListOf<Pair<String, String>>()
        val read = mutableListOf<String>()
        val messages = JSONArray()
        var opened = 0
        val kept = mutableMapOf<String, String>()
        val app = DiscoverController(
            { _, path, _, done -> read += path; done(HttpAnswer(200, JSONObject().put("messages", messages))) },
            { method, params, done ->
                val name = params.optString("session_id")
                when (method) {
                    "session.create" -> { open += "live-0"; done(AssistantFrame.Reply(1, sessionId = "live-0", storedId = "kept")) }
                    "session.resume" -> { opened++; open += "live-$opened"; done(AssistantFrame.Reply(1, sessionId = "live-$opened", storedId = "kept", running = true)) }
                    "session.active_list" -> done(AssistantFrame.Reply(1, result = JSONObject("""{"sessions":[{"id":"live-$opened","session_key":"kept","status":"working"}]}""")))
                    else -> if (name !in open) done(AssistantFrame.Reply(1, errorCode = 4001, errorMessage = "session not found")) else { said += method to name; done(AssistantFrame.Reply(1)) }
                }
            },
            object : ReadLaterStore {
                override fun get(name: String) = kept[name]
                override fun put(name: String, value: String?) { if (value == null) kept.remove(name) else kept[name] = value }
            }, { 1_000_000L },
        )
        app.start("가?", DiscoverKind.EXPLAIN, listOf(DiscoverPlace.WEB), "nova")
        messages.put(JSONObject().put("role", "user").put("content", "가?")).put(JSONObject().put("role", "assistant").put("content", "1. 값"))
        app.look()
        // It is read and kept under the name that stays.
        assertThat(read.single()).startsWith("/api/sessions/kept/messages")
        val planned = app.view.value.items.single()
        assertThat(planned.stage).isEqualTo(DiscoverStage.PLANNED)
        // The server was started anew meanwhile: no chat is open.
        open.clear()
        app.approve(planned.id)
        assertThat(app.view.value.items.single().stage).isEqualTo(DiscoverStage.SEARCHING)
        app.stop(planned.id)
        assertThat(said).containsExactly("prompt.submit" to "live-0", "prompt.submit" to "live-1", "session.interrupt" to "live-2").inOrder()
        assertThat(app.view.value.notice).isNull()
    }

    @Test
    fun `a bot that says nothing, one that refuses and one that is stopped leave something to try again`() {
        val server = Server()
        val app = server.controller()
        app.start("가?", DiscoverKind.EXPLAIN, listOf(DiscoverPlace.WEB), "nova")
        server.status = "idle"
        app.look()
        assertThat(app.view.value.items.single().busy).isTrue()
        server.time += ReadLaterController.A_TURN_MS + 1
        app.look()
        assertThat(app.view.value.items.single().stage).isEqualTo(DiscoverStage.FAILED)
        app.again(app.view.value.items.single().id)
        assertThat(server.calls.count { it.first == "session.create" }).isEqualTo(2)
        app.stop(app.view.value.items.single().id)
        assertThat(app.view.value.items.single().stage).isEqualTo(DiscoverStage.FAILED)
        assertThat(server.calls.last().second.getInt("execution_generation")).isEqualTo(4)
        server.refuses = true
        app.start("나?", DiscoverKind.CHECK, listOf(DiscoverPlace.WEB), "nova")
        assertThat(app.view.value.items.map { it.stage }.toSet()).containsExactly(DiscoverStage.FAILED)
        app.forget(app.view.value.items.first().id)
        assertThat(server.controller().view.value.items).hasSize(1)
    }
}
