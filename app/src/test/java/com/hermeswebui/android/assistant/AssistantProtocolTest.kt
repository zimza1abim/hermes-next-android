package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.webapp.GatewayEvent
import com.hermeswebui.android.webapp.TurnOutcome
import org.json.JSONObject
import org.junit.Test

class AssistantProtocolTest {
    @Test
    fun `gateway ready reports the session-authority contract`() {
        assertThat(AssistantProtocol.parse("""{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}"""))
            .isEqualTo(AssistantFrame.Ready(true))
        assertThat(AssistantProtocol.parse("""{"method":"event","params":{"type":"gateway.ready","payload":{}}}"""))
            .isEqualTo(AssistantFrame.Ready(false))
    }

    @Test
    fun `an older server gets only what it knows, a canonical one gets it all`() {
        fun sent(method: String, params: String, authority: Boolean) =
            JSONObject(AssistantProtocol.request(1, method, AssistantProtocol.asTaken(method, JSONObject(params), authority))).getJSONObject("params").let { p -> p.keys().asSequence().associateWith { p.get(it) } }
        val create = """{"request_id":"r","title":"t","hidden":true}"""
        assertThat(sent("session.create", create, true)).containsExactly("request_id", "r", "title", "t", "hidden", true)
        assertThat(sent("session.create", create, false)).containsExactly("idempotency_key", "r", "title", "t", "hidden", true)
        assertThat(sent("prompt.submit", """{"session_id":"s","submission_id":"x"}""", false)).containsExactly("session_id", "s")
        assertThat(sent("session.interrupt", """{"session_id":"s","execution_generation":3}""", false)).containsExactly("session_id", "s")
        assertThat(sent("session.interrupt", """{"session_id":"s","execution_generation":3}""", true)).containsExactly("session_id", "s", "execution_generation", 3)
        // What has the same name elsewhere is left as it is.
        assertThat(sent("approval.respond", """{"request_id":"r"}""", false)).containsExactly("request_id", "r")
    }

    @Test
    fun `reply chunks keep their segment and offset, and empty boundaries are dropped`() {
        assertThat(AssistantProtocol.parse(
            """{"method":"event","params":{"type":"message.delta","session_id":"s","payload":{"text":"Hi","segment":1,"offset":4}}}"""
        )).isEqualTo(AssistantFrame.Delta("s", "Hi", 1, 4))
        assertThat(AssistantProtocol.parse(
            """{"method":"event","params":{"type":"message.delta","session_id":"s","payload":{"text":null}}}"""
        )).isNull()
    }

    @Test
    fun `turn ends, approvals and window requests are recognised`() {
        assertThat(AssistantProtocol.parse(
            """{"method":"event","params":{"type":"message.complete","session_id":"s","payload":{"text":"Done","status":"complete"}}}"""
        )).isEqualTo(AssistantFrame.Completed("s", TurnOutcome.COMPLETE, "Done", null))
        val approval = AssistantProtocol.parse(
            """{"jsonrpc":"2.0","id":"a1","method":"approval","params":{"session_id":"s","command":"ls","choices":["once","deny"]}}"""
        ) as AssistantFrame.Request
        assertThat((approval.request as GatewayEvent.ApprovalRequested).command).isEqualTo("ls")
        assertThat(AssistantProtocol.parse("""{"jsonrpc":"2.0","id":5,"method":"preview.read","params":{}}"""))
            .isInstanceOf(AssistantFrame.WindowRequest::class.java)
    }

    @Test
    fun `a transcript reply yields the newest answer and the question it answered`() {
        val reply = AssistantProtocol.parse(
            """{"jsonrpc":"2.0","id":3,"result":{"session_id":"live","stored_session_id":"stored","running":false,"messages":[
                {"role":"user","text":"first"},{"role":"assistant","text":"one"},
                {"role":"user","text":"second"},{"role":"tool","text":"x"},{"role":"assistant","text":"two"}]}}"""
        ) as AssistantFrame.Reply
        assertThat(reply.ok).isTrue()
        assertThat(reply.sessionId).isEqualTo("live")
        assertThat(reply.storedId).isEqualTo("stored")
        assertThat(reply.lastAnswer).isEqualTo("two")
        assertThat(reply.lastQuestion).isEqualTo("second")
        val error = AssistantProtocol.parse("""{"jsonrpc":"2.0","id":4,"error":{"code":4000,"message":"bad"}}""") as AssistantFrame.Reply
        assertThat(error.ok).isFalse()
        assertThat(error.errorCode).isEqualTo(4000)
    }

    @Test
    fun `an image upload reply carries its path and type, and a refusal its message`() {
        val ok = AssistantProtocol.parse("""{"jsonrpc":"2.0","id":8,"result":{"attached":true,"path":"/u/a.jpg","mime":"image/jpeg"}}""") as AssistantFrame.Reply
        assertThat(ok.ok).isTrue()
        assertThat(ok.path).isEqualTo("/u/a.jpg")
        assertThat(ok.mime).isEqualTo("image/jpeg")
        val refused = AssistantProtocol.parse("""{"jsonrpc":"2.0","id":9,"result":{"attached":false,"message":"too big"}}""") as AssistantFrame.Reply
        assertThat(refused.ok).isFalse()
        assertThat(refused.errorMessage).isEqualTo("too big")
    }

    @Test
    fun `an external start names only a known mode`() {
        assertThat(AssistantActivity.parseMode("Translate")).isEqualTo(AssistantMode.TRANSLATE)
        assertThat(AssistantActivity.parseMode("summarize")).isEqualTo(AssistantMode.SUMMARY)
        assertThat(AssistantActivity.parseMode("delete everything")).isNull()
    }

    @Test
    fun `favourite models are read from Hermes's shared preferences in starred order`() {
        val stored = JSONObject().put("values", JSONObject().put("hermes.desktop.favorite-models",
            """["anthropic::claude-opus-5-5","bad","openai-codex::gpt-6.1-sol","anthropic::claude-opus-5-5"]"""))
        assertThat(AssistantProtocol.favourites(stored)).containsExactly(
            AssistantModel("anthropic", "claude-opus-5-5"),
            AssistantModel("openai-codex", "gpt-6.1-sol"),
        ).inOrder()
        assertThat(AssistantProtocol.favourites(JSONObject().put("values", JSONObject()))).isEmpty()
    }

    @Test
    fun `a chosen model and reasoning are pinned on the new chat only`() {
        val setup = ChatSetup(AssistantModel("anthropic", "claude-opus-5-5[1m]"), "high")
        val params = JSONObject(AssistantProtocol.create(3, false, "r", setup)).getJSONObject("params")
        assertThat(params.getString("model")).isEqualTo("claude-opus-5-5[1m]")
        assertThat(params.getString("provider")).isEqualTo("anthropic")
        assertThat(params.getString("reasoning_effort")).isEqualTo("high")
        val plain = JSONObject(AssistantProtocol.create(3, false, "r")).getJSONObject("params")
        assertThat(plain.has("model") || plain.has("reasoning_effort")).isFalse()
    }

    @Test
    fun `the model list keeps signed-in providers and drops unavailable models`() {
        val options = JSONObject("""{"providers":[
            {"slug":"anthropic","name":"Anthropic","authenticated":true,"models":["claude-opus-5-5","claude-old"],"unavailable_models":["claude-old"]},
            {"slug":"xai","name":"xAI","authenticated":false,"models":["grok-4.7"]},
            {"slug":"empty","name":"Empty","models":[]}]}""")
        assertThat(AssistantProtocol.catalog(options))
            .containsExactly(CatalogProvider("anthropic", "Anthropic", listOf(AssistantModel("anthropic", "claude-opus-5-5"))))
    }

    @Test
    fun `model ids read as short names`() {
        assertThat(modelName("claude-opus-5-5[1m]")).isEqualTo("Opus 5.5 · 1M")
        assertThat(modelName("gpt-6.1-sol")).isEqualTo("GPT 6.1 Sol")
        assertThat(modelName("gemini-4-argon")).isEqualTo("Gemini 4 Argon")
    }

    @Test
    fun `the sidebar feed becomes chat rows, a transcript reply history rows, and the roster bots`() {
        val list = AssistantProtocol.sidebar(JSONObject("""{"recents":{"sessions":[
            {"id":"a","title":"Trip","preview":"**first** `line`","last_active":1700000000.5,"pinned":true,"profile":"default","is_default_profile":true,"is_active":false},
            {"id":"b","title":"","started_at":12,"is_active":true,"profile":"patch-pilot","is_default_profile":false},{"title":"no id"}]},
            "messaging":{"sessions":[{"id":"t","title":"@me","source":"telegram","profile":"default"}]},
            "cron":{"sessions":[{"id":"c","title":"daily","source":"cron","profile":"usage-watch","is_default_profile":false}]}}"""))
        assertThat(list).containsExactly(
            ChatRow("a", "Trip", "first line", 1700000000.5, pinned = true, profile = "default"),
            ChatRow("b", null, null, 12.0, profile = "patch-pilot", defaultProfile = false),
            ChatRow("t", "@me", null, null, profile = "default", kind = ChatKind.MESSAGING, source = "telegram"),
            ChatRow("c", "daily", null, null, profile = "usage-watch", defaultProfile = false, kind = ChatKind.CRON),
        ).inOrder()
        assertThat(AssistantProtocol.sidebar(JSONObject("{}"))).isNull()

        val resumed = AssistantProtocol.parse("""{"jsonrpc":"2.0","id":5,"result":{"session_id":"live","messages":[
            {"role":"user","text":"hello"},{"role":"tool","name":"terminal","context":"ls -la"},
            {"role":"assistant","text":"hi"},{"role":"assistant","text":"  "},{"role":"system","text":"note"}]}}""") as AssistantFrame.Reply
        assertThat(resumed.history).containsExactly(HistoryRow(HistoryRole.USER, "hello"), HistoryRow(HistoryRole.ASSISTANT, "hi", work = BotWork(listOf(ToolUse("row-1", "terminal", "ls -la", running = false))))).inOrder()

        val roster = AssistantProtocol.parse("""{"jsonrpc":"2.0","id":6,"result":{"profiles":[
            {"name":"default","display_name":"Main","has_avatar":true},
            {"name":"patch-pilot","display_name":"x","ui_meta":{"hermes-bots":{"title":"Pilot"}},"has_avatar":false},{"name":"bare"}]}}""") as AssistantFrame.Reply
        assertThat(roster.profiles).containsExactly(
            ProfileRow("default", "Main", own = true), ProfileRow("patch-pilot", "Pilot", hasAvatar = false), ProfileRow("bare", "bare"),
        ).inOrder()
        val asset = AssistantProtocol.parse("""{"jsonrpc":"2.0","id":7,"result":{"found":true,"data":"data:image/png;base64,AA"}}""") as AssistantFrame.Reply
        assertThat(asset.asset).isEqualTo("data:image/png;base64,AA")
        assertThat(JSONObject(AssistantProtocol.resume(1, true, "s", "bot")).getJSONObject("params").getString("profile")).isEqualTo("bot")
    }

    @Test
    fun `a transcript keeps each row's own timestamp as epoch milliseconds`() {
        val resumed = AssistantProtocol.parse("""{"jsonrpc":"2.0","id":5,"result":{"session_id":"live","messages":[
            {"role":"user","text":"hello","timestamp":1700000000.25},
            {"role":"assistant","text":"hi","timestamp":1700000030000},
            {"role":"user","text":"again","timestamp":"1700000060"},
            {"role":"assistant","text":"no time"},
            {"role":"user","text":"zero","timestamp":0}]}}""") as AssistantFrame.Reply
        assertThat(resumed.history).containsExactly(
            HistoryRow(HistoryRole.USER, "hello", 1_700_000_000_250L),
            HistoryRow(HistoryRole.ASSISTANT, "hi", 1_700_000_030_000L),
            HistoryRow(HistoryRole.USER, "again", 1_700_000_060_000L),
            HistoryRow(HistoryRole.ASSISTANT, "no time"),
            HistoryRow(HistoryRole.USER, "zero"),
        ).inOrder()
    }

    @Test
    fun `reply parses numeric string or long ids and groups changed events`() {
        val longId = AssistantProtocol.parse("""{"jsonrpc":"2.0","id":42,"result":{"session_id":"s","status":"error"}}""") as AssistantFrame.Reply
        assertThat(longId.id).isEqualTo(42)
        assertThat(longId.status).isEqualTo("error")

        val stringId = AssistantProtocol.parse("""{"jsonrpc":"2.0","id":"17","result":{"session_id":"s"}}""") as AssistantFrame.Reply
        assertThat(stringId.id).isEqualTo(17)

        val changed = AssistantProtocol.parse("""{"method":"event","params":{"type":"groups.changed","payload":{"room_ids":["r1","r2"]}}}""")
        assertThat(changed).isEqualTo(AssistantFrame.GroupsChanged(setOf("r1", "r2")))

        val globalChanged = AssistantProtocol.parse("""{"method":"event","params":{"type":"groups.changed","payload":{}}}""")
        assertThat(globalChanged).isEqualTo(AssistantFrame.GroupsChanged(null))
    }

    private fun kept(vararg rows: String) = (AssistantProtocol.parse("""{"jsonrpc":"2.0","id":1,"result":{"session_id":"s","messages":[${rows.joinToString(",")}]}}""") as AssistantFrame.Reply)

    @Test
    fun `what Hermes itself put in a chat is nobody's message`() {
        val reply = kept(
            """{"role":"user","text":"빌드해 줘"}""", """{"role":"assistant","text":"돌려 놨어."}""",
            """{"role":"user","text":"[IMPORTANT: Background process p1 finished …]","display_kind":"process_complete","display_metadata":{"display_text":"build finished"}}""",
            """{"role":"assistant","text":"빌드가 끝났어."}""",
            """{"role":"user","text":"scaffold","display_kind":"hidden"}""", """{"role":"user","text":"copy","display_metadata":"{\"model_only\":true}"}""",
            """{"role":"user","text":"wake","display_kind":"internal_notification","display_metadata":{"presentation":"notice","display_text":"cron done"}}""",
            """{"role":"user","text":"[Background process p1 heartbeat #3 after 60s]"}""", """{"role":"user","text":"[IMPORTANT: Background process p2 matched]"}""", """{"role":"system","text":"Model: x","display_kind":"model_switch"}""",
            """{"role":"user","text":"질문","display_kind":"content_refused"}""", """{"role":"user","text":"/plan 정리","display_kind":"skill_invocation"}""", """{"role":"user","text":"끼어든 말","display_kind":"steer"}""",
        )
        assertThat(reply.history!!.map { Triple(it.role, it.text, it.kind) }).containsExactly(
            Triple(HistoryRole.USER, "빌드해 줘", null), Triple(HistoryRole.ASSISTANT, "돌려 놨어.", null), Triple(HistoryRole.NOTICE, "build finished", "process_complete"),
            Triple(HistoryRole.ASSISTANT, "빌드가 끝났어.", null), Triple(HistoryRole.NOTICE, "cron done", "internal_notification"), Triple(HistoryRole.NOTICE, "", null),
            Triple(HistoryRole.NOTICE, "Model: x", "model_switch"), Triple(HistoryRole.USER, "질문", null), Triple(HistoryRole.NOTICE, "", "content_refused"),
            Triple(HistoryRole.USER, "/plan 정리", null), Triple(HistoryRole.USER, "끼어든 말", null),
        ).inOrder()
    }

    @Test
    fun `the last question is one somebody asked`() {
        assertThat(kept("""{"role":"user","text":"빌드해 줘"}""", """{"role":"user","text":"[…]","display_kind":"process_complete"}""", """{"role":"assistant","text":"끝"}""").lastQuestion).isEqualTo("빌드해 줘")
    }

    @Test
    fun `what a bot did for an answer is there again when the chat is opened again`() {
        val rows = kept(
            """{"role":"user","text":"가능해?"}""", """{"role":"assistant","text":"구조부터 볼게.","reasoning":"생성기를 봐야겠다"}""",
            """{"role":"tool","name":"terminal","context":"grep -r  blush .","tool_call_id":"c1"}""", """{"role":"tool","name":"read_file","context":"a.ts"}""",
            """{"role":"assistant","text":"가능해."}""", """{"role":"user","text":"고마워"}""", """{"role":"assistant","text":"응.","reasoning":"인사다"}""",
        ).history!!
        assertThat(rows.map { it.work.steps.size }).containsExactly(0, 0, 3, 0, 0).inOrder()
        assertThat(rows[2].work.steps).containsExactly(Thought("생성기를 봐야겠다", open = false), ToolUse("c1", "terminal", "grep -r blush .", running = false), ToolUse("row-3", "read_file", "a.ts", running = false)).inOrder()
    }

    @Test
    fun `a question another device sent comes with the answer it starts`() {
        val started = AssistantProtocol.parse("""{"jsonrpc":"2.0","method":"event","params":{"type":"message.start","session_id":"s","payload":{"user_text":"이거 봐 줘","user_attachment_refs":["@file:a.pdf"]}}}""") as AssistantFrame.Started
        assertThat(started.asked).isEqualTo("이거 봐 줘\n@file:a.pdf")
    }
}
