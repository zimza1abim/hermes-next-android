package com.hermeswebui.android.assistant

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** What a bot is, as `profiles.describe` reads it from its profile. */
internal data class BotDetail(
    val description: String,
    val soul: String,
    val model: AssistantModel?,
    /** How many skills and MCP servers are on. */
    val skills: Int? = null,
    val servers: Int? = null,
)

/** Something a bot can use or be reached by, with its switch: a skill, a tool, a plugin, an MCP server, a channel. */
internal data class BotSwitch(
    /** What the server calls it. */
    val key: String,
    val title: String,
    val detail: String?,
    val on: Boolean,
    val note: String? = null,
    /** It has no switch here, and why: it still needs keys or a sign-in, say. */
    val fixed: String? = null,
    /** An MCP server of the bot's own, which can be taken out; one a plugin brought cannot. */
    val removable: Boolean = false,
    /** The server is reached with a sign-in of its own. */
    val signIn: Boolean = false,
)

internal data class BotProject(val name: String, val place: String?)

/** One thing the bot remembers. [text] is only the beginning when [cut]. */
internal data class BotMemory(val id: String, val aboutUser: Boolean, val text: String, val cut: Boolean)

internal data class ModelUse(val model: String, val provider: String?, val tokens: Long, val calls: Long)

internal data class BotUsage(val days: Int, val chats: Long, val calls: Long, val read: Long, val written: Long, val cost: Double, val models: List<ModelUse>)

/** A model the server wants a yes for before it is set, and why. */
internal data class ModelQuestion(val model: AssistantModel, val message: String)

/** How a try of an MCP server went: its tools, or what was wrong. */
internal data class McpTry(val running: Boolean = false, val tools: List<String>? = null, val error: String? = null)

internal enum class BotPart { SKILL, TOOL, PLUGIN, MCP, CHANNEL }

internal data class BotView(
    /** The profile all of this belongs to; empty before a bot was opened. */
    val profile: String = "",
    val detail: BotDetail? = null,
    val failed: Boolean = false,
    /** How long the bot thinks before it answers, as its settings say. */
    val effort: String? = null,
    val models: Catalog = Catalog(),
    /** The models that take over in turn; null until they were read. */
    val spares: List<SpareModel>? = null,
    val parts: Map<BotPart, Listing<BotSwitch>> = emptyMap(),
    val projects: Listing<BotProject> = Listing(),
    val memories: Listing<BotMemory> = Listing(),
    val usage: Listing<BotUsage> = Listing(),
    val usageDays: Int = 30,
    /** What is on its way to the server, by [slot]. */
    val saving: Set<String> = emptySet(),
    val question: ModelQuestion? = null,
    val tries: Map<String, McpTry> = emptyMap(),
    val notice: String? = null,
) {
    fun part(part: BotPart): Listing<BotSwitch> = parts[part] ?: Listing()

    fun saving(part: BotPart, key: String): Boolean = slot(part, key) in saving

    companion object {
        const val NAME = "name"
        const val PICTURE = "picture"
        const val MODEL = "model"
        const val EFFORT = "effort"
        const val SPARES = "spares"
        const val SOUL = "soul"
        const val DESCRIPTION = "description"
        const val MEMORY = "memory"
        const val NEW_MCP = "new-mcp"

        fun slot(part: BotPart, key: String) = "$part/$key"
    }
}

/** The answers of the server a bot's page is made from. Pure parsing; no Android. */
internal object BotProtocol {
    const val META = "hermes-bots"

    fun detail(reply: JSONObject?): BotDetail? {
        // Without the text itself an editor would save an empty one over it.
        val soul = reply?.opt("soul") as? String ?: return null
        val model = reply.optJSONObject("model")
        val name = model?.let { text(it, "default") }
        fun on(list: String) = rows(reply.optJSONArray(list)) { row -> row.takeIf { it.opt("enabled") != false } }?.size
        return BotDetail(text(reply, "description").orEmpty(), soul, name?.let { AssistantModel(text(model, "provider").orEmpty(), it) }, on("skills"), on("mcp_servers"))
    }

    fun skills(reply: Any?): List<BotSwitch>? = rows(reply as? JSONArray) { row ->
        val name = text(row, "name") ?: return@rows null
        BotSwitch(name, name, text(row, "description")?.take(DETAIL), row.opt("enabled") != false, text(row, "category"),
            fixed = if (text(row, "revoked") != null) "쓸 수 없게 된 스킬이에요" else null)
    }?.sortedBy { it.title.lowercase() }

    fun tools(reply: Any?): List<BotSwitch>? = rows(reply as? JSONArray) { row ->
        val name = text(row, "name") ?: return@rows null
        val on = row.opt("enabled") == true
        BotSwitch(name, text(row, "label") ?: name, text(row, "description")?.take(DETAIL), on, if (on && row.opt("configured") == false) "설정 필요" else null)
    }

    fun mcp(reply: Any?): List<BotSwitch>? = rows((reply as? JSONObject)?.optJSONArray("servers")) { row ->
        val name = text(row, "name") ?: return@rows null
        val plugin = text(row, "plugin")
        BotSwitch(name, name, text(row, "url") ?: text(row, "command") ?: text(row, "description"), row.opt("enabled") != false,
            plugin?.let { "플러그인 $it" } ?: text(row, "transport"), removable = plugin == null && text(row, "source") != "plugin", signIn = text(row, "auth") == "oauth")
    }

    /** `plugins.manage` with `list`. */
    fun plugins(reply: JSONObject?): List<BotSwitch>? = rows(reply?.optJSONArray("plugins")) { row ->
        val key = text(row, "key") ?: text(row, "name") ?: return@rows null
        BotSwitch(key, text(row, "name") ?: key, text(row, "description")?.take(DETAIL), text(row, "status") == "enabled", text(row, "version"),
            // Without it nobody could sign in any more, this app included.
            fixed = if (key.startsWith("dashboard_auth/")) "서버 로그인에 쓰여서 여기서는 바꿀 수 없어요" else null)
    }?.sortedWith(compareByDescending<BotSwitch> { it.on }.thenBy { it.title.lowercase() })

    fun channels(reply: Any?): List<BotSwitch>? = rows((reply as? JSONObject)?.optJSONArray("platforms")) { row ->
        val id = text(row, "id") ?: return@rows null
        val on = row.opt("enabled") == true
        val ready = row.opt("configured") == true
        BotSwitch(id, text(row, "name") ?: id, text(row, "error_message")?.takeIf { on } ?: text(row, "description")?.take(DETAIL), on, channelState(text(row, "state"), on, ready),
            // One that is on can always be switched off; one that was never set up has nothing to switch on.
            fixed = if (!on && !ready) "웹 버전에서 먼저 연결해 주세요" else null)
    }?.sortedWith(compareByDescending<BotSwitch> { it.on }.thenByDescending { it.fixed == null }.thenBy { it.title.lowercase() })

    private fun channelState(state: String?, on: Boolean, ready: Boolean): String? = when {
        !ready -> "설정 안 됨"
        !on -> "꺼짐"
        state == "connected" || state == "shared" -> "연결됨"
        state == "retrying" -> "다시 연결하는 중"
        state == "pending_restart" -> "게이트웨이를 다시 시작하면 연결돼요"
        state == "gateway_stopped" -> "게이트웨이가 꺼져 있어요"
        state == "startup_failed" || state == "fatal" -> "연결하지 못했어요"
        else -> state
    }

    fun projects(reply: JSONObject?): List<BotProject>? = rows(reply?.optJSONArray("projects")) { row ->
        if (row.opt("archived") == true) null else text(row, "name")?.let { BotProject(it, text(row, "primary_path")) }
    }

    /** `/api/learning/graph`: the memory nodes carry the ids, the cards at the same places the words. */
    fun memories(reply: Any?): List<BotMemory>? {
        val graph = reply as? JSONObject ?: return null
        val nodes = rows(graph.optJSONArray("nodes")) { row -> text(row, "id")?.takeIf { row.opt("kind") == "memory" } } ?: return null
        val cards = rows(graph.optJSONArray("memory")) { it } ?: return null
        // Out of step, a change would reach another memory than the one shown.
        if (nodes.size != cards.size) return null
        return nodes.zip(cards) { id, card ->
            val body = text(card, "body") ?: text(card, "title").orEmpty()
            BotMemory(id, card.opt("source") == "profile", body.trim(), body.length >= MEMORY_CUT)
        }
    }

    fun usage(reply: Any?): BotUsage? {
        val usage = reply as? JSONObject ?: return null
        val totals = usage.optJSONObject("totals") ?: return null
        val spent = number(totals, "total_actual_cost").takeIf { it > 0 } ?: number(totals, "total_estimated_cost")
        return BotUsage(
            number(usage, "period_days").toInt(), number(totals, "total_sessions").toLong(), number(totals, "total_api_calls").toLong(),
            number(totals, "total_input").toLong() + number(totals, "total_cache_read").toLong(), number(totals, "total_output").toLong(), spent,
            rows(usage.optJSONArray("by_model")) { row ->
                text(row, "model")?.let { ModelUse(it, text(row, "billing_provider"), (number(row, "input_tokens") + number(row, "cache_read_tokens") + number(row, "output_tokens")).toLong(), number(row, "api_calls").toLong()) }
            }.orEmpty().filter { it.tokens > 0 || it.calls > 0 }.sortedByDescending { it.tokens },
        )
    }

    /**
     * The `profiles.configure` call that writes [patch] into what the Hermes apps keep about [profile] (its name,
     * what its picture is), or null when [roster] does not have it. The server replaces the whole block, so all the
     * rest of it goes along, with the revision it was read at: a change made meanwhile elsewhere is refused, not undone.
     */
    fun metaWrite(roster: JSONObject?, profile: String, patch: Map<String, Any>): JSONObject? {
        val row = rows(roster?.optJSONArray("profiles")) { row -> row.takeIf { it.opt("name") == profile } }?.firstOrNull() ?: return null
        val block = row.optJSONObject("ui_meta")?.optJSONObject(META)?.let { JSONObject(it.toString()) } ?: JSONObject()
        // A pointer older apps kept; no app reads it any more, and Desktop drops it too.
        block.remove("chat")
        patch.forEach { (key, value) -> block.put(key, value) }
        val call = JSONObject().put("name", profile).put("ui_meta", JSONObject().put(META, block))
        // A server without revisions refuses a call that names one.
        row.optJSONObject("ui_meta_revisions")?.let { call.put("ui_meta_expected_revisions", JSONObject().put(META, it.optInt(META, 0).coerceAtLeast(0))) }
        return call
    }

    /** Whether `profiles.configure` wrote [section]. */
    fun applied(reply: JSONObject?, section: String): Boolean = reply?.optJSONObject("applied")?.opt(section) == true

    fun conflicted(reply: JSONObject?): Boolean = reply?.optJSONObject("applied")?.optJSONObject("ui_meta_conflicts")?.let { it.length() > 0 } == true

    /** An address an MCP server can be added by, or null. */
    fun mcpAddress(typed: String): String? = typed.trim().takeIf { address ->
        val uri = runCatching { java.net.URI(address) }.getOrNull()
        (uri?.scheme.equals("https", true) || uri?.scheme.equals("http", true)) && !uri?.host.isNullOrBlank()
    }

    private fun <T : Any> rows(list: JSONArray?, read: (JSONObject) -> T?): List<T>? =
        list?.let { (0 until it.length()).mapNotNull { index -> it.optJSONObject(index)?.let(read) } }

    private fun text(obj: JSONObject, name: String): String? = (obj.opt(name) as? String)?.takeIf { it.isNotBlank() }

    private fun number(obj: JSONObject, name: String): Double = (obj.opt(name) as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: 0.0

    private const val DETAIL = 200
    /** How much of a memory the graph carries. */
    private const val MEMORY_CUT = 1_200
}

/**
 * One bot's settings: read when its page is opened, and each change written on its own, at once. Everything
 * names the profile it is for, and an answer that comes after another bot was opened is dropped, so nothing
 * of one bot is shown or saved as another's. Main thread only.
 */
internal class BotSettings(
    /** One gateway call; answers null when the server did not. What can take long goes here. */
    private val rpc: (method: String, params: JSONObject, done: (AssistantFrame.Reply?) -> Unit) -> Unit,
    /**
     * One HTTP call; answers null when it failed or was refused. These go out one after another, together with
     * what signs the sockets in (see `SignInGate`), so nothing slow may go here.
     */
    private val http: (method: String, path: String, body: JSONObject?, done: (Any?) -> Unit) -> Unit,
    /** The bots of the server are not what they were: name, picture. */
    private val changed: () -> Unit,
    /** A bot's new picture as a data URL, or null when it has none any more. */
    private val pictured: (profile: String, data: String?) -> Unit,
) {
    private val _view = MutableStateFlow(BotView())
    val view: StateFlow<BotView> = _view
    private val profile: String get() = _view.value.profile
    /** The newest read of each thing, so an older answer does not overwrite it. */
    private val reads = mutableMapOf<String, Int>()

    fun open(name: String) {
        if (name != profile) {
            reads.clear()
            _view.value = BotView(name)
        }
        refresh(Pane.BOT)
    }

    fun noticeShown() = update { it.copy(notice = null) }

    /** Reads what [pane] shows; what was read before stays until the answer is here. */
    fun refresh(pane: Pane) {
        if (profile.isEmpty()) return
        when (pane) {
            Pane.BOT -> {
                describe()
                readPart(BotPart.PLUGIN)
            }
            Pane.BOT_MODEL -> {
                readModels()
                readEffort()
                readSpares()
            }
            Pane.BOT_PROVIDERS -> readModels()
            Pane.BOT_SKILLS -> readPart(BotPart.SKILL)
            Pane.BOT_TOOLS -> {
                describe()
                readPart(BotPart.TOOL)
            }
            Pane.BOT_PLUGINS -> readPart(BotPart.PLUGIN)
            Pane.BOT_MCP -> readPart(BotPart.MCP)
            Pane.BOT_CHANNELS -> readPart(BotPart.CHANNEL)
            Pane.BOT_SOUL -> describe()
            Pane.BOT_PROJECTS -> readProjects()
            Pane.BOT_MEMORY -> readMemories()
            Pane.BOT_USAGE -> readUsage(_view.value.usageDays)
            else -> Unit
        }
    }

    // region reading

    private fun describe() {
        val mine = turn("detail")
        update { it.copy(failed = false) }
        rpc("profiles.describe", JSONObject().put("name", profile)) { reply ->
            if (!mine()) return@rpc
            val detail = BotProtocol.detail(reply?.result?.takeIf { reply.ok })
            update { if (detail != null) it.copy(detail = detail) else it.copy(failed = true) }
        }
    }

    private fun readSpares() {
        val mine = turn("spares")
        // As it is saved, without what the server would fill in: this is written back.
        http("GET", "/api/config" + scope() + "&include_defaults=false", null) { reply ->
            if (mine()) SpareModel.read(reply)?.let { read -> update { it.copy(spares = read) } }
        }
    }

    /** The spare models in this order and no others. They are shown so at once, and as they were when the server refuses. */
    fun setSpares(spares: List<SpareModel>) {
        val before = _view.value.spares ?: return
        if (BotView.SPARES in _view.value.saving) return
        val mine = same()
        update { it.copy(spares = spares) }
        save(BotView.SPARES) { done ->
            val to = scope()
            // The whole list is written, so it has to be the one that was shown: another app may have changed it since.
            http("GET", "/api/config$to&include_defaults=false", null) { now ->
                val saved = SpareModel.read(now)
                if (saved == null || !SpareModel.same(saved, before)) {
                    if (mine()) update { it.copy(spares = saved ?: before) }
                    done(if (saved == null) "예비 모델을 저장하지 못했어요" else "다른 곳에서 바뀌어서 새로 읽었어요. 다시 해 주세요")
                } else http("PUT", "/api/config$to", SpareModel.write(spares)) { reply ->
                    if (reply == null && mine()) update { it.copy(spares = before) }
                    done(if (reply == null) "예비 모델을 저장하지 못했어요" else null)
                }
            }
        }
    }

    private fun readModels() {
        val mine = turn("models")
        update { it.copy(models = it.models.copy(loading = true, failed = false)) }
        rpc("model.options", JSONObject().put("profile", profile)) { reply ->
            if (!mine()) return@rpc
            val providers = reply?.result?.takeIf { reply.ok }?.let(AssistantProtocol::catalog)
            update { it.copy(models = if (providers != null) Catalog(providers) else it.models.copy(loading = false, failed = it.models.providers.isEmpty())) }
        }
    }

    private fun readEffort() {
        val mine = turn("effort")
        rpc("config.get", JSONObject().put("key", "reasoning").put("profile", profile)) { reply ->
            if (mine() && reply?.ok == true) update { it.copy(effort = reply.result?.opt("value") as? String ?: it.effort) }
        }
    }

    private fun readPart(part: BotPart) {
        val mine = turn("part/$part")
        update { it.copy(parts = it.parts + (part to it.part(part).copy(loading = true, failed = false))) }
        fun take(rows: List<BotSwitch>?) {
            if (!mine()) return
            update { now ->
                val old = now.part(part)
                // A switch still on its way keeps what the user made of it.
                // Two skills can share a name, and the server switches them by it: they are one here.
                val kept = rows?.distinctBy { it.key }?.map { row -> if (now.saving(part, row.key)) old.rows.firstOrNull { it.key == row.key } ?: row else row }
                now.copy(parts = now.parts + (part to if (kept != null) Listing(kept) else old.copy(loading = false, failed = true)))
            }
        }
        when (part) {
            BotPart.SKILL -> http("GET", "/api/skills" + scope(), null) { take(BotProtocol.skills(it)) }
            BotPart.TOOL -> http("GET", "/api/tools/toolsets" + scope(), null) { take(BotProtocol.tools(it)) }
            BotPart.MCP -> http("GET", "/api/mcp/servers" + scope(), null) { take(BotProtocol.mcp(it)) }
            BotPart.CHANNEL -> http("GET", "/api/messaging/platforms" + scope(), null) { take(BotProtocol.channels(it)) }
            BotPart.PLUGIN -> rpc("plugins.manage", JSONObject().put("action", "list").put("profile", profile)) { reply ->
                take(BotProtocol.plugins(reply?.result?.takeIf { reply.ok }))
            }
        }
    }

    private fun readProjects() {
        val mine = turn("projects")
        update { it.copy(projects = it.projects.copy(loading = true, failed = false)) }
        rpc("projects.list", JSONObject().put("profile", profile)) { reply ->
            if (!mine()) return@rpc
            val rows = BotProtocol.projects(reply?.result?.takeIf { reply.ok })
            update { it.copy(projects = if (rows != null) Listing(rows) else it.projects.copy(loading = false, failed = true)) }
        }
    }

    private fun readMemories() {
        val mine = turn("memories")
        update { it.copy(memories = it.memories.copy(loading = true, failed = false)) }
        http("GET", "/api/learning/graph" + scope(), null) { reply ->
            if (!mine()) return@http
            val rows = BotProtocol.memories(reply)
            update { it.copy(memories = if (rows != null) Listing(rows) else it.memories.copy(loading = false, failed = true)) }
        }
    }

    fun readUsage(days: Int) {
        val mine = turn("usage")
        update { it.copy(usageDays = days, usage = it.usage.copy(loading = true, failed = false)) }
        http("GET", "/api/analytics/usage?days=$days&" + scope().drop(1), null) { reply ->
            if (!mine()) return@http
            val usage = BotProtocol.usage(reply)
            update { it.copy(usage = if (usage != null) Listing(listOf(usage)) else it.usage.copy(loading = false, failed = true)) }
        }
    }

    // endregion
    // region changing

    /** The name everybody sees; the profile's id stays what it is. */
    fun rename(title: String) {
        val name = title.trim().ifEmpty { return }
        save(BotView.NAME) { done -> writeMeta(mapOf("title" to name)) { ok -> done(if (ok) "이름을 바꿨어요" else "이름을 바꾸지 못했어요"); if (ok) changed() } }
    }

    /** [jpeg] is the new picture in Base64. */
    fun setPicture(jpeg: String) {
        val data = "data:image/jpeg;base64,$jpeg"
        writePicture(JSONObject().put("data", data), "photo") { ok, whose ->
            if (ok) pictured(whose, data)
            if (ok) "사진을 바꿨어요" else "사진을 바꾸지 못했어요"
        }
    }

    fun clearPicture() = writePicture(JSONObject().put("clear", true), "shape") { ok, whose ->
        if (ok) pictured(whose, null)
        if (ok) "기본 얼굴로 되돌렸어요" else "사진을 지우지 못했어요"
    }

    private fun writePicture(what: JSONObject, kind: String, said: (ok: Boolean, whose: String) -> String) {
        val whose = profile
        save(BotView.PICTURE) { done ->
            rpc("profiles.set_asset", what.put("name", whose).put("asset", "avatar")) { reply ->
                val ok = reply?.ok == true && reply.result?.opt("ok") != false
                done(said(ok, whose))
                // Hermes Desktop also goes by this note of what the picture is; without it the picture still shows.
                if (ok) writeMeta(mapOf("imageKind" to kind, "custom" to true), whose) { changed() }
            }
        }
    }

    /** Reads the block as it is now and writes it back changed; one written meanwhile is read again. */
    private fun writeMeta(patch: Map<String, Any>, whose: String = profile, tries: Int = 3, done: (Boolean) -> Unit) {
        rpc("profiles.list", JSONObject()) { roster ->
            val call = BotProtocol.metaWrite(roster?.result?.takeIf { roster.ok }, whose, patch) ?: return@rpc done(false)
            rpc("profiles.configure", call) { reply ->
                val result = reply?.result?.takeIf { reply.ok }
                if (BotProtocol.conflicted(result) && tries > 1) writeMeta(patch, whose, tries - 1, done) else done(BotProtocol.applied(result, "ui_meta"))
            }
        }
    }

    /** The model of the bot's new chats. The server may ask first, about its price say; [sure] is the yes to that. */
    fun pickModel(model: AssistantModel, sure: Boolean = false) {
        update { it.copy(question = null) }
        val call = JSONObject().put("name", profile).put("model", model.model).put("provider", model.provider)
        if (sure) call.put("confirm_expensive_model", true)
        val mine = same()
        save(BotView.MODEL) { done ->
            rpc("profiles.configure", call) { reply ->
                val result = reply?.result?.takeIf { reply.ok }
                val asks = result?.opt("confirm_required") == true && !sure
                when {
                    asks -> {
                        if (mine()) update { it.copy(question = ModelQuestion(model, (result?.opt("confirm_message") as? String).orEmpty())) }
                        done(null)
                    }
                    BotProtocol.applied(result, "model") -> {
                        if (mine()) update { it.copy(detail = it.detail?.copy(model = model)) }
                        done("새 대화부터 ${modelName(model.model)} 모델로 답해요")
                    }
                    else -> done("모델을 바꾸지 못했어요")
                }
            }
        }
    }

    fun dropQuestion() = update { it.copy(question = null) }

    fun setEffort(effort: String) {
        val before = _view.value.effort
        val mine = same()
        update { it.copy(effort = effort) }
        save(BotView.EFFORT) { done ->
            rpc("config.set", JSONObject().put("key", "reasoning").put("value", effort).put("profile", profile)) { reply ->
                if (reply?.ok != true && mine()) update { it.copy(effort = before) }
                done(if (reply?.ok == true) null else "생각 수준을 바꾸지 못했어요")
            }
        }
    }

    fun saveSoul(text: String) = saveText(BotView.SOUL, "soul", JSONObject().put("content", text), "성격을 저장했어요") { it.copy(soul = text) }

    fun saveDescription(text: String) =
        saveText(BotView.DESCRIPTION, "description", JSONObject().put("description", text.trim()), "소개를 저장했어요") { it.copy(description = text.trim()) }

    private fun saveText(slot: String, what: String, body: JSONObject, said: String, change: (BotDetail) -> BotDetail) {
        val mine = same()
        save(slot) { done ->
            http("PUT", "/api/profiles/${HermesAdminProtocol.encPath(profile)}/$what", body) { reply ->
                if (reply != null && mine()) update { it.copy(detail = it.detail?.let(change)) }
                done(if (reply != null) said else "저장하지 못했어요. 쓴 글은 그대로 있어요")
            }
        }
    }

    /** Switches one thing on or off. It shows at once, and goes back when the server does not take it. */
    fun switch(part: BotPart, row: BotSwitch, on: Boolean) {
        val slot = BotView.slot(part, row.key)
        if (row.fixed != null || slot in _view.value.saving) return
        val mine = same()
        fun show(value: Boolean) = update { now ->
            now.copy(parts = now.parts + (part to now.part(part).let { list -> list.copy(rows = list.rows.map { if (it.key == row.key) it.copy(on = value) else it }) }))
        }
        show(on)
        save(slot) { done ->
            fun settled(ok: Boolean, note: String? = null) {
                if (!ok && mine()) show(!on)
                done(if (ok) note else "${row.title}: 바꾸지 못했어요")
            }
            val name = HermesAdminProtocol.encPath(row.key)
            val body = JSONObject().put("enabled", on).put("profile", profile)
            when (part) {
                BotPart.SKILL -> http("PUT", "/api/skills/toggle", body.put("name", row.key)) { settled(it != null) }
                BotPart.TOOL -> http("PUT", "/api/tools/toolsets/$name", body) { settled(it != null) }
                BotPart.MCP -> http("PUT", "/api/mcp/servers/$name/enabled", body) { settled(it != null) }
                BotPart.CHANNEL -> http("PUT", "/api/messaging/platforms/$name", body) {
                    settled(it != null)
                    // Whether it is connected now only the server knows.
                    if (mine()) readPart(part)
                }
                BotPart.PLUGIN -> rpc("plugins.manage", JSONObject().put("action", "toggle").put("key", row.key).put("enable", on).put("profile", profile)) { reply ->
                    settled(reply?.ok == true && reply.result?.opt("ok") != false,
                        "${row.title}: 게이트웨이를 다시 시작하면 적용돼요".takeIf { reply?.result?.opt("restart_required") == true })
                }
            }
        }
    }

    /** Adds a server at [address]; [token] goes to the bot's own settings on the server and nowhere on this phone. */
    fun addMcp(name: String, address: String, token: String, added: () -> Unit) {
        val url = BotProtocol.mcpAddress(address) ?: return
        val body = JSONObject().put("name", name.trim()).put("url", url).put("profile", profile)
        if (token.isNotBlank()) body.put("auth", "header").put("bearer_token", token.trim())
        val mine = same()
        save(BotView.NEW_MCP) { done ->
            http("POST", "/api/mcp/servers", body) { reply ->
                done(if (reply != null) "${name.trim()}: 추가했어요" else "추가하지 못했어요. 이름이 겹치는지, 주소가 맞는지 확인해 주세요")
                if (reply != null && mine()) {
                    added()
                    readPart(BotPart.MCP)
                }
            }
        }
    }

    fun removeMcp(row: BotSwitch) {
        if (!row.removable) return
        val mine = same()
        save(BotView.slot(BotPart.MCP, row.key)) { done ->
            http("DELETE", "/api/mcp/servers/${HermesAdminProtocol.encPath(row.key)}" + scope(), null) { reply ->
                done(if (reply != null) "${row.title}: 지웠어요" else "${row.title}: 지우지 못했어요")
                if (mine()) readPart(BotPart.MCP)
            }
        }
    }

    /** Connects to an MCP server once and says what it offers. */
    fun tryMcp(row: BotSwitch) {
        if (_view.value.tries[row.key]?.running == true) return
        val mine = same()
        update { it.copy(tries = it.tries + (row.key to McpTry(running = true))) }
        rpc("mcp.servers.test", JSONObject().put("name", row.key).put("profile", profile)) { reply ->
            if (!mine()) return@rpc
            val answer = reply?.result?.takeIf { reply.ok }
            val tools = answer?.takeIf { it.opt("ok") == true }?.optJSONArray("tools")
                ?.let { list -> (0 until list.length()).mapNotNull { (list.opt(it) as? String) ?: list.optJSONObject(it)?.opt("name") as? String } }
            val error = if (tools != null) null else (answer?.opt("error") as? String)?.takeIf { it.isNotBlank() } ?: if (answer?.opt("oauth_needed") == true) "로그인이 필요해요" else "서버가 답하지 않았어요"
            update { it.copy(tries = it.tries + (row.key to McpTry(tools = tools, error = error))) }
        }
    }

    /** The whole of [memory] for editing, or null when it cannot be read any more. */
    fun readMemory(memory: BotMemory, done: (String?) -> Unit) {
        if (!memory.cut) return done(memory.text)
        val mine = same()
        http("GET", "/api/learning/node?id=${HermesAdminProtocol.encPath(memory.id)}&" + scope().drop(1), null) { reply ->
            if (mine()) done((reply as? JSONObject)?.opt("content") as? String)
        }
    }

    fun saveMemory(memory: BotMemory, text: String) = changeMemory("PUT", memory, text.trim().ifEmpty { return }, "기억을 고쳤어요", "기억을 고치지 못했어요")

    fun forget(memory: BotMemory) = changeMemory("DELETE", memory, null, "기억을 지웠어요", "기억을 지우지 못했어요")

    private fun changeMemory(method: String, memory: BotMemory, text: String?, said: String, refused: String) {
        val mine = same()
        val body = JSONObject().put("id", memory.id).put("profile", profile)
        if (text != null) body.put("content", text)
        save(BotView.MEMORY) { done ->
            http(method, "/api/learning/node" + scope(), body) { reply ->
                done(if (reply != null) said else "$refused. 그사이 바뀌었을 수 있어요")
                // Every id carries its place in the list, so all of them are read again.
                if (mine()) readMemories()
            }
        }
    }

    // endregion

    /** Marks [slot] as on its way while [work] runs; what it says at the end is shown while the same bot is open. */
    private fun save(slot: String, work: (done: (said: String?) -> Unit) -> Unit) {
        if (slot in _view.value.saving) return
        val mine = same()
        update { it.copy(saving = it.saving + slot) }
        work { said -> if (mine()) update { it.copy(saving = it.saving - slot, notice = said ?: it.notice) } }
    }

    /** Whether the bot open now is still the one open when this was made. */
    private fun same(): () -> Boolean {
        val whose = profile
        return { profile == whose }
    }

    private fun turn(what: String): () -> Boolean {
        val whose = profile
        val number = (reads[what] ?: 0) + 1
        reads[what] = number
        return { profile == whose && reads[what] == number }
    }

    private fun scope() = "?profile=" + java.net.URLEncoder.encode(profile, "UTF-8")

    private inline fun update(change: (BotView) -> BotView) {
        _view.value = change(_view.value)
    }
}
