package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class BotSettingsTest {
    private class Rpc(val method: String, val params: JSONObject, val done: (AssistantFrame.Reply?) -> Unit) {
        fun ok(result: String) = done(AssistantFrame.Reply(1, result = JSONObject(result)))
        fun refused() = done(AssistantFrame.Reply(1, errorCode = 5064))
    }

    private class Http(val method: String, val path: String, val body: JSONObject?, val done: (Any?) -> Unit)

    private val calls = mutableListOf<Rpc>()
    private val requests = mutableListOf<Http>()
    private var changes = 0
    private val pictures = mutableListOf<Pair<String, String?>>()
    private val bots = BotSettings(
        rpc = { method, params, done -> calls += Rpc(method, params, done) },
        http = { method, path, body, done -> requests += Http(method, path, body, done) },
        changed = { changes++ },
        pictured = { profile, data -> pictures += profile to data },
    )
    private val view get() = bots.view.value

    private fun open(name: String) {
        bots.open(name)
        calls.clear()
        requests.clear()
    }

    private fun roster(meta: String, revision: Int? = 4) =
        """{"profiles":[{"name":"default"},{"name":"nova","ui_meta":{"hermes-bots":$meta,"other":{"x":1}}${revision?.let { ""","ui_meta_revisions":{"hermes-bots":$it}""" }.orEmpty()}}]}"""

    @Test
    fun `opening a bot asks about that bot and nobody else`() {
        bots.open("한 봇")
        assertThat(calls.map { it.method }).containsExactly("profiles.describe", "plugins.manage")
        assertThat(calls.first { it.method == "profiles.describe" }.params.toString()).isEqualTo("""{"name":"한 봇"}""")
        assertThat(calls.first { it.method == "plugins.manage" }.params.getString("profile")).isEqualTo("한 봇")
        // The HTTP calls wait for each other and hold up a reconnect, so opening a page makes none.
        assertThat(requests).isEmpty()
        bots.refresh(Pane.BOT_SKILLS)
        assertThat(requests.single().path).isEqualTo("/api/skills?profile=%ED%95%9C+%EB%B4%87")
    }

    @Test
    fun `what can take long goes over the socket`() {
        open("nova")
        bots.refresh(Pane.BOT_MODEL)
        val server = BotSwitch("files", "files", null, true)
        bots.tryMcp(server)
        bots.tryMcp(server)
        assertThat(calls.map { it.method }).containsExactly("model.options", "config.get", "mcp.servers.test")
        assertThat(calls.all { it.params.getString("profile") == "nova" }).isTrue()
        // The bot's settings as they are saved come from nowhere else, and quickly.
        assertThat(requests.map { it.path }).containsExactly("/api/config?profile=nova&include_defaults=false")
        assertThat(view.tries["files"]!!.running).isTrue()
        calls.last().ok("""{"ok":true,"tools":[{"name":"read"},{"name":"write"}]}""")
        assertThat(view.tries["files"]!!.tools).containsExactly("read", "write").inOrder()
        bots.tryMcp(server)
        calls.last().ok("""{"ok":false,"tools":[],"oauth_needed":true}""")
        assertThat(view.tries["files"]!!.error).isEqualTo("로그인이 필요해요")
    }

    @Test
    fun `an answer for the bot that was open before is not shown as this one's`() {
        bots.open("nova")
        val described = calls.first { it.method == "profiles.describe" }
        bots.refresh(Pane.BOT_SKILLS)
        val skills = requests.single()
        open("atlas")
        described.ok("""{"soul":"nova's","description":"nova","model":{}}""")
        skills.done(JSONArray("""[{"name":"pdf"}]"""))
        assertThat(view.profile).isEqualTo("atlas")
        assertThat(view.detail).isNull()
        assertThat(view.part(BotPart.SKILL).rows).isEmpty()
    }

    @Test
    fun `a new name keeps everything else the apps know about the bot`() {
        open("nova")
        bots.rename("  김아무개 ")
        calls.single().also { assertThat(it.method).isEqualTo("profiles.list") }.ok(roster("""{"title":"Nova","shape":"cat","chat":"old"}"""))
        val write = calls.last()
        assertThat(write.method).isEqualTo("profiles.configure")
        assertThat(write.params.getString("name")).isEqualTo("nova")
        val block = write.params.getJSONObject("ui_meta").getJSONObject("hermes-bots")
        assertThat(block.getString("title")).isEqualTo("김아무개")
        assertThat(block.getString("shape")).isEqualTo("cat")
        assertThat(block.has("chat")).isFalse()
        assertThat(write.params.getJSONObject("ui_meta").has("other")).isFalse()
        assertThat(write.params.getJSONObject("ui_meta_expected_revisions").getInt("hermes-bots")).isEqualTo(4)
        assertThat(changes).isEqualTo(0)
        write.ok("""{"ok":true,"applied":{"ui_meta":true}}""")
        assertThat(changes).isEqualTo(1)
        assertThat(view.saving).isEmpty()
        assertThat(view.notice).isEqualTo("이름을 바꿨어요")
    }

    @Test
    fun `a name changed elsewhere meanwhile is read again instead of undone`() {
        open("nova")
        bots.rename("새 이름")
        calls.last().ok(roster("""{"title":"Nova"}"""))
        calls.last().ok("""{"ok":false,"applied":{"ui_meta":false,"ui_meta_conflicts":{"hermes-bots":{"expected":4,"actual":5}}}}""")
        assertThat(calls.last().method).isEqualTo("profiles.list")
        calls.last().ok(roster("""{"title":"Nova","color":"red"}""", 5))
        assertThat(calls.last().params.getJSONObject("ui_meta_expected_revisions").getInt("hermes-bots")).isEqualTo(5)
        assertThat(calls.last().params.getJSONObject("ui_meta").getJSONObject("hermes-bots").getString("color")).isEqualTo("red")
    }

    @Test
    fun `a server without revisions is not sent one, and one that does not know the bot is not written to`() {
        assertThat(BotProtocol.metaWrite(JSONObject(roster("{}", null)), "nova", mapOf("title" to "x"))!!.has("ui_meta_expected_revisions")).isFalse()
        assertThat(BotProtocol.metaWrite(JSONObject(roster("{}")), "gone", mapOf("title" to "x"))).isNull()
        assertThat(BotProtocol.metaWrite(null, "nova", mapOf("title" to "x"))).isNull()
    }

    @Test
    fun `a picture belongs to the bot it was picked for, also when another is open by then`() {
        open("nova")
        bots.setPicture("QUJD")
        val set = calls.single()
        assertThat(set.method).isEqualTo("profiles.set_asset")
        assertThat(set.params.getString("name")).isEqualTo("nova")
        assertThat(set.params.getString("data")).isEqualTo("data:image/jpeg;base64,QUJD")
        bots.open("atlas")
        calls.clear()
        set.ok("""{"ok":true}""")
        assertThat(pictures).containsExactly("nova" to "data:image/jpeg;base64,QUJD")
        assertThat(view.notice).isNull()
        calls.single { it.method == "profiles.list" }.ok(roster("""{"title":"Nova"}"""))
        assertThat(calls.last().params.getString("name")).isEqualTo("nova")
    }

    @Test
    fun `a refused picture changes nothing`() {
        open("nova")
        bots.setPicture("QUJD")
        calls.single().refused()
        assertThat(pictures).isEmpty()
        assertThat(calls).hasSize(1)
        assertThat(view.notice).isEqualTo("사진을 바꾸지 못했어요")
    }

    @Test
    fun `a model the server asks about is only set after a yes`() {
        bots.open("nova")
        calls.first { it.method == "profiles.describe" }.ok("""{"soul":"","model":{"provider":"a","default":"old"}}""")
        calls.clear()
        val wanted = AssistantModel("a", "dear-model")
        bots.pickModel(wanted)
        assertThat(calls.single().params.has("confirm_expensive_model")).isFalse()
        calls.single().ok("""{"ok":true,"applied":{},"confirm_required":true,"confirm_message":"${'$'}20"}""")
        assertThat(view.question).isEqualTo(ModelQuestion(wanted, "${'$'}20"))
        assertThat(view.detail!!.model!!.model).isEqualTo("old")
        bots.pickModel(wanted, sure = true)
        assertThat(view.question).isNull()
        assertThat(calls.last().params.getBoolean("confirm_expensive_model")).isTrue()
        calls.last().ok("""{"ok":true,"applied":{"model":true}}""")
        assertThat(view.detail!!.model).isEqualTo(wanted)
    }

    @Test
    fun `a switch shows at once and goes back when it is refused`() {
        bots.open("nova")
        bots.refresh(Pane.BOT_SKILLS)
        requests.single().done(JSONArray("""[{"name":"pdf","enabled":true},{"name":"pdf","enabled":true},{"name":"bad","enabled":false,"revoked":"unsafe"}]"""))
        requests.clear()
        val rows = view.part(BotPart.SKILL).rows
        assertThat(rows.map { it.key }).containsExactly("bad", "pdf")
        bots.switch(BotPart.SKILL, rows.first { it.key == "bad" }, true)
        assertThat(requests).isEmpty()
        val pdf = rows.first { it.key == "pdf" }
        bots.switch(BotPart.SKILL, pdf, false)
        // A second tap while it is on its way does not send another.
        bots.switch(BotPart.SKILL, pdf, false)
        val sent = requests.single()
        assertThat(sent.path).isEqualTo("/api/skills/toggle")
        assertThat(sent.body!!.getString("profile")).isEqualTo("nova")
        assertThat(sent.body.getBoolean("enabled")).isFalse()
        assertThat(view.part(BotPart.SKILL).rows.first { it.key == "pdf" }.on).isFalse()
        // A list read while the change is on its way does not flip it back on screen.
        bots.refresh(Pane.BOT_SKILLS)
        requests.last().done(JSONArray("""[{"name":"pdf","enabled":true}]"""))
        assertThat(view.part(BotPart.SKILL).rows.single().on).isFalse()
        sent.done(null)
        assertThat(view.part(BotPart.SKILL).rows.single().on).isTrue()
        assertThat(view.notice).isEqualTo("pdf: 바꾸지 못했어요")
    }

    @Test
    fun `a personality that could not be read is never one to save over`() {
        assertThat(BotProtocol.detail(JSONObject("""{"description":"x"}"""))).isNull()
        assertThat(BotProtocol.detail(JSONObject("""{"soul":""}"""))).isEqualTo(BotDetail("", "", null))
        assertThat(BotProtocol.detail(JSONObject("""{"soul":"s","skills":[{"name":"a"},{"name":"b","enabled":false}],"mcp_servers":[]}"""))).isEqualTo(BotDetail("", "s", null, 1, 0))
        open("nova")
        bots.saveSoul("새 성격")
        assertThat(requests.single().method + " " + requests.single().path).isEqualTo("PUT /api/profiles/nova/soul")
        requests.single().done(null)
        assertThat(view.detail).isNull()
        assertThat(view.notice).contains("저장하지 못했어요")
    }

    @Test
    fun `what a bot remembers keeps its id, and a list out of step is not shown`() {
        val nodes = """[{"id":"pdf","kind":"skill"},{"id":"memory:memory:0:aa","kind":"memory"},{"id":"memory:profile:1:bb","kind":"memory"}]"""
        val cards = """[{"source":"memory","title":"t","body":"서버는 밤에 점검한다"},{"source":"profile","title":"t","body":"커피를 좋아한다"}]"""
        assertThat(BotProtocol.memories(JSONObject("""{"nodes":$nodes,"memory":$cards}"""))).containsExactly(
            BotMemory("memory:memory:0:aa", false, "서버는 밤에 점검한다", false), BotMemory("memory:profile:1:bb", true, "커피를 좋아한다", false),
        ).inOrder()
        assertThat(BotProtocol.memories(JSONObject("""{"nodes":$nodes,"memory":[]}"""))).isNull()
        open("nova")
        bots.forget(BotMemory("memory:memory:0:aa", false, "x", false))
        assertThat(requests.single().method).isEqualTo("DELETE")
        assertThat(requests.single().body!!.getString("id")).isEqualTo("memory:memory:0:aa")
        assertThat(requests.single().body!!.getString("profile")).isEqualTo("nova")
    }

    @Test
    fun `an MCP server is added by a web address only, and its token goes with that one call`() {
        listOf("", "npx files", "ftp://x/y", "https://", "javascript:alert(1)").forEach { assertThat(BotProtocol.mcpAddress(it)).isNull() }
        open("nova")
        bots.addMcp("a", "npx files", "") {}
        assertThat(requests).isEmpty()
        var added = false
        bots.addMcp(" github ", " https://api.example.com/mcp ", " secret ") { added = true }
        assertThat(requests.single().body.toString()).isEqualTo(
            JSONObject().put("name", "github").put("url", "https://api.example.com/mcp").put("profile", "nova").put("auth", "header").put("bearer_token", "secret").toString(),
        )
        assertThat(view.toString()).doesNotContain("secret")
        requests.first().done(JSONObject())
        assertThat(added).isTrue()
    }

    @Test
    fun `servers, channels and plugins say what can be done with them`() {
        val servers = BotProtocol.mcp(JSONObject("""{"servers":[{"name":"files","command":"npx files","source":"config","transport":"stdio"},{"name":"cal","url":"https://x","source":"plugin","plugin":"calendar","enabled":false,"auth":"oauth"}]}"""))!!
        assertThat(servers.map { it.removable }).containsExactly(true, false).inOrder()
        assertThat(servers.last()).isEqualTo(BotSwitch("cal", "cal", "https://x", false, "플러그인 calendar", signIn = true))
        val channels = BotProtocol.channels(JSONObject("""{"platforms":[{"id":"slack","name":"Slack"},{"id":"telegram","name":"Telegram","enabled":true,"configured":true,"state":"connected"},{"id":"discord","name":"Discord","enabled":false,"configured":true}]}"""))!!
        assertThat(channels.map { it.key to (it.fixed == null) }).containsExactly("telegram" to true, "discord" to true, "slack" to false).inOrder()
        assertThat(channels.first().note).isEqualTo("연결됨")
        val plugins = BotProtocol.plugins(JSONObject("""{"plugins":[{"name":"b","key":"x/b","status":"disabled"},{"name":"c","key":"c","status":"enabled"},{"name":"basic","key":"dashboard_auth/basic","status":"enabled"}]}"""))!!
        assertThat(plugins.map { it.key to it.on }).containsExactly("dashboard_auth/basic" to true, "c" to true, "x/b" to false).inOrder()
        // Switching off what the sign-in needs would lock this app out of the server.
        open("nova")
        bots.switch(BotPart.PLUGIN, plugins.first(), false)
        assertThat(calls).isEmpty()
        assertThat(BotProtocol.mcp(JSONArray("[]"))).isNull()
        assertThat(BotProtocol.skills(null)).isNull()
    }

    @Test
    fun `usage adds what was read from the cache, and reads in Korean units`() {
        val usage = BotProtocol.usage(JSONObject("""{"period_days":30,"totals":{"total_input":10,"total_cache_read":90,"total_output":null,"total_sessions":3,"total_api_calls":7,"total_estimated_cost":1.5,"total_actual_cost":0},
            "by_model":[{"model":"a","input_tokens":1},{"model":"b","input_tokens":5,"billing_provider":"p"},{"model":"none"}]}"""))!!
        assertThat(usage.read).isEqualTo(100)
        assertThat(usage.cost).isEqualTo(1.5)
        assertThat(usage.models.map { it.model }).containsExactly("b", "a").inOrder()
        assertThat(BotProtocol.usage(JSONObject("{}"))).isNull()
        assertThat(listOf(999L, 12_345L, 1_234_567L, 250_000_000L).map(::tokens)).containsExactly("999", "1.2만", "123만", "2.5억").inOrder()
    }

    @Test
    fun `spare models are written over the list that was shown and no other`() {
        fun config(vararg models: String) = JSONObject().put("fallback_providers", JSONArray(models.map { JSONObject().put("provider", "p").put("model", it) }))
        open("nova")
        bots.refresh(Pane.BOT_MODEL)
        requests.single().done(config("a", "b"))
        val turned = view.spares!!.reversed()
        bots.setSpares(turned)
        assertThat(view.spares).isEqualTo(turned)
        requests.last().done(config("a", "b"))
        assertThat(requests.last().method).isEqualTo("PUT")
        assertThat(requests.last().body!!.getJSONObject("config").getJSONArray("fallback_providers").getJSONObject(0).getString("model")).isEqualTo("b")
        requests.last().done(JSONObject())
        assertThat(view.saving).isEmpty()
        // Desktop has added one since: that one is shown, and nothing is written.
        bots.setSpares(emptyList())
        requests.last().done(config("b", "a", "c"))
        assertThat(requests.last().method).isEqualTo("GET")
        assertThat(view.spares!!.map { it.model }).containsExactly("b", "a", "c").inOrder()
        // Refused: as it was.
        bots.setSpares(emptyList())
        requests.last().done(config("b", "a", "c"))
        requests.last().done(null)
        assertThat(view.spares).hasSize(3)
        assertThat(view.notice).contains("저장하지 못했어요")
    }

    @Test
    fun `back leads up one page at a time`() {
        assertThat(Pane.BOT_MCP.parent).isEqualTo(Pane.BOT)
        assertThat(Pane.THEME.parent).isEqualTo(Pane.MENU)
        assertThat(Pane.MENU.parent).isEqualTo(Pane.LIST)
        assertThat(Pane.CRON.parent).isEqualTo(Pane.LIST)
        assertThat(DockTab.entries.map { it.pane }).containsExactlyElementsIn(Pane.entries.filter { it.docked })
        assertThat(Pane.entries.filter { it.ofBot }).containsExactly(
            Pane.BOT, Pane.BOT_MODEL, Pane.BOT_PROVIDERS, Pane.BOT_SKILLS, Pane.BOT_CHANNELS, Pane.BOT_PLUGINS, Pane.BOT_MCP,
            Pane.BOT_PROJECTS, Pane.BOT_CRON, Pane.BOT_ARTIFACTS, Pane.BOT_KANBAN, Pane.BOT_SOUL, Pane.BOT_MEMORY, Pane.BOT_USAGE, Pane.BOT_TOOLS,
        )
        assertThat(listOf(Pane.CRON, Pane.MENU, Pane.BOT, Pane.BOT_SOUL).map { it.depth }).isInStrictOrder()
    }
}
