package com.hermeswebui.android.assistant

import com.hermeswebui.android.webapp.ApprovalChoice
import com.hermeswebui.android.webapp.Decision
import com.hermeswebui.android.webapp.GatewayEvent
import com.hermeswebui.android.webapp.GatewayProtocol
import com.hermeswebui.android.webapp.RpcId
import com.hermeswebui.android.webapp.TurnOutcome
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** One frame of the assistant's own gateway socket, reduced to what the panel shows. */
sealed interface AssistantFrame {
    /** `gateway.ready`; [authority] is the canonical session-authority contract. */
    data class Ready(val authority: Boolean) : AssistantFrame

    /** The answer to one of the panel's calls. Fields the reply does not carry are null. */
    data class Reply(
        val id: Int,
        val errorCode: Int? = null,
        val errorMessage: String? = null,
        val sessionId: String? = null,
        val storedId: String? = null,
        val running: Boolean? = null,
        /** `session.resume` status (e.g. "complete", "error", "interrupted", "idle", "running"). */
        val status: String? = null,
        /** `session.resume`: the requests still waiting for an answer; null when the server does not say. */
        val openRequests: List<GatewayEvent.PromptRequest>? = null,
        /** Which run of the chat the reply is about; a canonical server wants it named to stop or correct that run. */
        val generation: Int? = null,
        /** `session.resume`: names the event stream [AssistantProtocol.eventsSince] reads. */
        val epoch: String? = null,
        /** `session.resume` of a legacy server: the running answer as far as it is written. */
        val inflight: String? = null,
        /** `profiles.describe`의 SOUL.md 본문. 앱은 읽기만 한다. */
        val soul: String? = null,
        /** What the same answer says the bot is for: its description. */
        val role: String? = null,
        /** The newest assistant text of a transcript reply, and the user text it answered. */
        val lastAnswer: String? = null,
        val lastQuestion: String? = null,
        /** The newest user text of a transcript reply when no answer follows it. */
        val newestQuestion: String? = null,
        /** An image upload's answer: whether it was attached, its server path and type. */
        val attached: Boolean? = null,
        val path: String? = null,
        val mime: String? = null,
        /** A transcript reply's rows, oldest first. */
        val history: List<HistoryRow>? = null,
        /** A `profiles.list` answer. */
        val profiles: List<ProfileRow>? = null,
        /** A `profiles.get_asset` answer's image, as a data URL. */
        val asset: String? = null,
        /** The whole `result` object, for replies read by their own fields (slash commands). */
        val result: JSONObject? = null,
        /** An error's `data` object (`groups.send` marks a refusal that posted nothing `admitted: false`). */
        val errorData: JSONObject? = null,
    ) : AssistantFrame {
        val ok: Boolean get() = errorCode == null && errorMessage == null

        /** An older server's word for a chat it has, but not open. */
        val notOpen: Boolean get() = errorCode == 4001 || errorMessage.orEmpty().contains("session not found", ignoreCase = true)
    }

    /** [asked] is what another device asked, for those who only watch. */
    data class Started(val sessionId: String, val at: ReplayCursor? = null, val generation: Int? = null, val asked: String? = null) : AssistantFrame

    /** The server stopped sending this chat's events because the phone fell behind; the chat has to be resumed. */
    data class Gap(val sessionId: String) : AssistantFrame

    /**
     * A reply chunk. [segment] and [offset] (UTF-16 units of the segment already sent) let a chunk the
     * server sends again be dropped.
     */
    data class Delta(override val sessionId: String, val text: String, val segment: Int?, val offset: Int?, override val at: ReplayCursor? = null,
        val generation: Int? = null) : Streamed

    /** A part of the running answer's stream, at its place in it. */
    sealed interface Streamed : AssistantFrame {
        val sessionId: String
        val at: ReplayCursor?
    }
    /** A tool call began or ended. An empty [id] is one the model is still writing down. */
    data class Tool(override val sessionId: String, val id: String, val name: String, val detail: String?, val running: Boolean, val took: Double? = null, override val at: ReplayCursor? = null) : Streamed
    /** A piece of what the model thinks, or the [whole] of it; empty when it only began to. */
    data class Thinking(override val sessionId: String, val text: String, val whole: Boolean = false, override val at: ReplayCursor? = null) : Streamed
    /** The server makes room in a long chat, or is done with it. */
    data class Tidying(override val sessionId: String, val on: Boolean, override val at: ReplayCursor? = null) : Streamed
    data class Completed(val sessionId: String, val outcome: TurnOutcome, val text: String?, val error: String?) : AssistantFrame

    data class Request(val request: GatewayEvent.PromptRequest) : AssistantFrame

    /** The server withdrew requests: one id, or every approval with [requestIds] (empty is all of them). */
    data class Withdrawn(val sessionId: String, val rpcId: RpcId?, val requestIds: Set<String>?) : AssistantFrame

    /** A request only a window showing the session can answer; the panel declines it. */
    data class WindowRequest(val rpcId: RpcId) : AssistantFrame

    /** `groups.changed` broadcast; [roomIds] is null on process-wide changes (every open room re-reads). */
    data class GroupsChanged(val roomIds: Set<String>?) : AssistantFrame
}

/**
 * The gateway calls the panel makes (hermes-agent `apps/shared/src/gateway-contract.generated.ts`).
 * Canonical servers (`session_authority`) and legacy `hermes serve` take slightly different params.
 */
/** A place in a chat's event stream. A new [epoch] (the server restarted) counts from the beginning again. */
data class ReplayCursor(val epoch: String, val seq: Long)

/** The answer being written as `session.events.since` repeats it; [fromStart] when its beginning is in it. */
data class Replay(val frames: List<AssistantFrame.Streamed>, val fromStart: Boolean)

/** One signed-in provider and the models it serves. */
data class CatalogProvider(val slug: String, val name: String, val models: List<AssistantModel>)

object AssistantProtocol {
    /** A pre-admission refusal of an unknown param (4000) or a capability (4094): safe to resend without it. */
    val PRE_ADMISSION_CODES = setOf(4000, 4094)
    private val WINDOW_OWNED = setOf("preview.read", "preview.act", "terminal.read", "window.read", "tour")

    fun capabilities(id: Int): String = call(id, "client.capabilities", JSONObject().put("server_requests", true))

    /** [setup] pins this chat's model and reasoning only; Hermes's own settings are left as they are. */
    fun create(id: Int, authority: Boolean, requestId: String, setup: ChatSetup = ChatSetup(), profile: String? = null): String =
        call(id, "session.create", profile, JSONObject().apply {
            if (authority) put("request_id", requestId) else put("idempotency_key", requestId)
            setup.model?.let { put("model", it.model).put("provider", it.provider) }
            setup.effort?.let { put("reasoning_effort", it) }
        })

    /**
     * Canonical servers take uploaded photos as `attachments` (path and type). A legacy server keeps
     * them queued on the session from `image.attach_bytes` and its replies carry no type, so none are named.
     */
    fun submit(id: Int, sessionId: String, text: String, submissionId: String?, images: List<ImageAttachment> = emptyList(),
               profile: String? = null, surface: String? = null): String {
        val attachments = images.filter { it.path != null && it.mime != null }
        return call(id, "prompt.submit", profile, JSONObject().put("session_id", sessionId).put("text", text).apply {
            if (submissionId != null) put("submission_id", submissionId)
            if (surface != null) put("surface", surface)
            if (attachments.isNotEmpty()) put("attachments", JSONArray(attachments.map { JSONObject().put("path", it.path).put("mime", it.mime) }))
        })
    }

    fun attachImage(id: Int, sessionId: String, base64: String, filename: String, profile: String? = null): String =
        call(id, "image.attach_bytes", profile, JSONObject().put("session_id", sessionId).put("content_base64", base64).put("filename", filename))

    /** A file that is no photo; the answer's `ref_text` is how the question names it. */
    fun attachFile(id: Int, sessionId: String, base64: String, mime: String, filename: String, profile: String? = null): String =
        call(id, "file.attach", profile, JSONObject().put("session_id", sessionId).put("data_url", "data:$mime;base64,$base64").put("name", filename))

    /** Reattaches to [storedId] after a reconnect; the transcript tells how a turn ended while away. */
    fun resume(id: Int, authority: Boolean, storedId: String, profile: String? = null): String =
        call(id, "session.resume", profile, JSONObject().put("session_id", storedId)
            .apply { if (!authority) put("inline_images", false) })

    /** Everything the chat's stream had after [seq], so what was written while the phone was away is not lost. */
    fun eventsSince(id: Int, sessionId: String, epoch: String, seq: Long, profile: String? = null): String =
        call(id, "session.events.since", profile, JSONObject().put("session_id", sessionId).put("last_seen", seq).put("replay_epoch", epoch))

    /** The running answer's part of an [eventsSince] reply; null when the server no longer has the events. */
    fun replay(result: JSONObject?): Replay? {
        if (result == null || result.opt("snapshot_required") == true) return null
        val events = result.optJSONArray("events") ?: return null
        val frames = mutableListOf<AssistantFrame.Streamed>()
        var fromStart = false
        for (index in 0 until events.length()) {
            val event = events.optJSONObject(index) ?: continue
            // The stream also holds the chat's earlier answers; only the last one is running.
            if (text(event, "type") == "message.start") {
                frames.clear()
                fromStart = true
            } else streamed(event)?.let(frames::add)
        }
        return Replay(frames, fromStart)
    }

    /** What an event adds to the running answer: text of it, or what the bot does beside writing. Null for any other event. */
    private fun streamed(params: JSONObject): AssistantFrame.Streamed? {
        val type = text(params, "type")
        if (type == "message.delta") return delta(params)
        val payload = params.optJSONObject("payload") ?: JSONObject()
        val sessionId = text(params, "session_id") ?: text(payload, "session_id") ?: return null
        return when (type) {
            "tool.start", "tool.generating", "tool.complete" -> {
                val name = text(payload, "name") ?: return null
                val detail = (text(payload, "context") ?: text(payload, "preview"))?.replace(GAPS, " ")?.trim()?.take(MAX_DETAIL)
                AssistantFrame.Tool(sessionId, if (type == "tool.generating") "" else text(payload, "tool_id") ?: name, name, detail, running = type != "tool.complete",
                    took = (payload.opt("duration_s") as? Number)?.toDouble(), at = cursor(params))
            }
            // `thinking.delta` is not thinking but the words of a spinner.
            "reasoning.started" -> AssistantFrame.Thinking(sessionId, "", at = cursor(params))
            "reasoning.delta", "reasoning.available" ->
                (payload.opt("text") as? String)?.takeIf { it.isNotEmpty() }?.let { AssistantFrame.Thinking(sessionId, it, whole = type == "reasoning.available", at = cursor(params)) }
            "status.update" -> when (text(payload, "kind")) {
                "compacting", "compressing" -> AssistantFrame.Tidying(sessionId, true, cursor(params))
                "compacted", "ready" -> AssistantFrame.Tidying(sessionId, false, cursor(params))
                else -> null
            }
            else -> null
        }
    }

    private fun delta(params: JSONObject): AssistantFrame.Delta? {
        val payload = params.optJSONObject("payload") ?: return null
        val sessionId = text(params, "session_id") ?: text(payload, "session_id") ?: return null
        val chunk = (payload.opt("text") as? String)?.takeIf { it.isNotEmpty() } ?: return null
        return AssistantFrame.Delta(sessionId, chunk, int(payload, "segment"), int(payload, "offset"), cursor(params), int(params, "execution_generation"))
    }

    private fun cursor(params: JSONObject): ReplayCursor? =
        (params.opt("seq") as? Number)?.toLong()?.let { seq -> text(params, "replay_epoch")?.let { ReplayCursor(it, seq) } }

    /** `command.dispatch` refuses a built-in it does not run itself with this code; `slash.exec` runs it. */
    const val NOT_DISPATCHABLE = 4018

    /** Every slash command of [profile]: built-ins, user and plugin commands, and skills. */
    fun commandsCatalog(id: Int, sessionId: String?, profile: String? = null): String =
        call(id, "commands.catalog", profile, JSONObject().apply { sessionId?.let { put("session_id", it) } })

    fun commandDispatch(id: Int, sessionId: String, name: String, arg: String, profile: String? = null): String =
        call(id, "command.dispatch", profile, JSONObject().put("session_id", sessionId).put("name", name).put("arg", arg))

    fun slashExec(id: Int, sessionId: String, command: String, profile: String? = null): String =
        call(id, "slash.exec", profile, JSONObject().put("session_id", sessionId).put("command", command.trim()))

    /**
     * The menu rows of a `commands.catalog` result, by kind: skills, plugin commands, user commands, then
     * the built-ins. Each kind is in alphabetical order, and each name appears once.
     */
    fun slashCatalog(result: JSONObject): List<SlashItem> {
        val described = mutableMapOf<String, String>()
        result.optJSONArray("pairs")?.let { pairs ->
            for (i in 0 until pairs.length()) {
                val pair = pairs.optJSONArray(i) ?: continue
                val name = (pair.opt(0) as? String)?.takeIf { it.startsWith("/") } ?: continue
                described.putIfAbsent(name, (pair.opt(1) as? String).orEmpty())
            }
        }
        val kinds = linkedMapOf(SLASH_SKILLS to mutableListOf<SlashItem>(), SLASH_PLUGINS to mutableListOf(), SLASH_USER to mutableListOf(), SLASH_BUILT_IN to mutableListOf())
        val seen = mutableSetOf<String>()
        fun add(name: String, text: String, kind: String) {
            if (seen.add(name)) kinds.getValue(kind) += SlashItem(name, text, kind)
        }
        result.optJSONObject("skills")?.keys()?.forEach { key ->
            val name = if (key.startsWith("/")) key else "/$key"
            add(name, described[name].orEmpty().ifEmpty { "스킬" }, SLASH_SKILLS)
        }
        val categories = result.optJSONArray("categories")
        for (c in 0 until (categories?.length() ?: 0)) {
            val group = categories?.optJSONObject(c) ?: continue
            val kind = when (group.opt("name")) { "Plugin commands" -> SLASH_PLUGINS; "User commands" -> SLASH_USER; else -> SLASH_BUILT_IN }
            val pairs = group.optJSONArray("pairs") ?: continue
            for (i in 0 until pairs.length()) {
                val pair = pairs.optJSONArray(i) ?: continue
                val name = (pair.opt(0) as? String)?.takeIf { it.startsWith("/") } ?: continue
                add(name, (pair.opt(1) as? String).orEmpty(), kind)
            }
        }
        return kinds.values.flatMap { rows -> rows.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }) }
    }

    const val SLASH_SKILLS = "스킬"
    const val SLASH_PLUGINS = "플러그인"
    const val SLASH_USER = "내 명령"
    const val SLASH_BUILT_IN = "기본 명령"

    /** The rows whose name or description contains what follows the `/`, in the menu's own order. */
    fun filterSlash(items: List<SlashItem>, typed: String): List<SlashItem> {
        val query = typed.removePrefix("/").trim()
        if (query.isEmpty()) return items
        return items.filter { it.name.contains(query, ignoreCase = true) || it.description.contains(query, ignoreCase = true) }
    }

    /** Stops the running answer. [generation] says which run is meant; a canonical server refuses the call without it. */
    fun interrupt(id: Int, sessionId: String, profile: String? = null, generation: Int? = null): String =
        call(id, "session.interrupt", profile, JSONObject().put("session_id", sessionId).apply { if (generation != null) put("execution_generation", generation) })

    /**
     * Gives the running answer something more to go by. While the model writes, only what it is writing is
     * given up and it goes on with [text]; during a tool it is told once the tool is done.
     */
    fun redirect(id: Int, sessionId: String, text: String, profile: String? = null, generation: Int? = null): String =
        call(id, "session.redirect", profile, JSONObject().put("session_id", sessionId).put("text", text)
            .apply { if (generation != null) put("execution_generation", generation) })

    /** Whether the running answer took the [redirect]. */
    fun redirected(reply: AssistantFrame.Reply): Boolean = reply.ok && reply.result?.opt("status").let { it == "redirected" || it == "queued" }

    /** The bots: this server's own profile first, then every profile it serves. */
    fun listProfiles(id: Int): String = call(id, "profiles.list", JSONObject().put("include_sessions", true))

    /** `profiles.describe` 읽기 전용: SOUL.md 본문을 받아 온다(앱은 쓰지 않는다). */
    fun describeProfile(id: Int, profile: String?, name: String): String =
        call(id, "profiles.describe", profile, JSONObject().put("name", name))

    fun avatar(id: Int, profile: String): String =
        call(id, "profiles.get_asset", JSONObject().put("asset", "avatar").put("name", profile))

    /** A [choice] the server did not offer is no answer: it must not turn into another one. */
    fun approval(request: GatewayEvent.ApprovalRequested, allow: Boolean, choice: ApprovalChoice? = null, profile: String? = null): String? =
        (if (choice != null) choice.takeIf { it in request.choices } else GatewayProtocol.choiceFor(if (allow) Decision.ALLOW else Decision.DENY, request.choices))
            ?.let { GatewayProtocol.encodeApproval(request, it, profile) }

    /** Encodes a clarify response for [request]; returns null if no question carries a valid qid or answer. */
    fun clarifyAnswer(request: GatewayEvent.ClarifyRequested, answers: Map<String, String>, profile: String? = null): String? {
        val validQids = request.questions.mapNotNull { it.qid }.toSet()
        if (validQids.isEmpty()) return null
        val filtered = linkedMapOf<String, String>()
        for (qid in validQids) {
            val value = answers[qid]?.trim()
            if (!value.isNullOrEmpty()) filtered[qid] = value
        }
        if (filtered.isEmpty()) return null
        return GatewayProtocol.encodeClarify(request, filtered, profile)
    }

    fun notShown(rpcId: RpcId): String = GatewayProtocol.encodeNotShown(rpcId)

    fun ping(id: String): String = GatewayProtocol.encodePing(id)

    /** [profile] routes the call to another profile the server serves; null is the server's own. */
    private fun call(id: Int, method: String, profile: String?, params: JSONObject): String =
        call(id, method, if (profile.isNullOrEmpty()) params else params.put("profile", profile))

    /** A call as [params] have it, for what has no name of its own here. */
    fun request(id: Int, method: String, params: JSONObject): String = call(id, method, params)

    /**
     * [params] as a server takes them that is no canonical one ([authority]): it knows some under another name and
     * refuses a call with any it does not know.
     */
    fun asTaken(method: String, params: JSONObject, authority: Boolean): JSONObject {
        if (authority) return params
        val taken = JSONObject(params.toString())
        when (method) {
            "session.create" -> taken.remove("request_id")?.let { taken.put("idempotency_key", it) }
            "prompt.submit" -> taken.remove("submission_id")
            "session.interrupt" -> taken.remove("execution_generation")
        }
        return taken
    }

    private fun call(id: Int, method: String, params: JSONObject): String =
        JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params).toString()

    fun parse(raw: String): AssistantFrame? {
        val frame = runCatching { JSONTokener(raw).nextValue() as? JSONObject }.getOrNull() ?: return null
        val method = frame.opt("method") as? String
        if (method == null) return parseReply(frame)
        if (method in WINDOW_OWNED) return RpcId.of(frame.opt("id"))?.let(AssistantFrame::WindowRequest)
        val params = frame.optJSONObject("params")
        if (method == "event" && params != null) {
            val payload = params.optJSONObject("payload") ?: JSONObject()
            val sessionId = text(params, "session_id") ?: text(payload, "session_id")
            when (text(params, "type")) {
                "gateway.ready" -> return AssistantFrame.Ready(payload.opt("session_authority") == true)
                "message.start" -> return sessionId?.let { AssistantFrame.Started(it, cursor(params), int(params, "execution_generation"), asked(payload)) }
                "message.delta", "tool.start", "tool.generating", "tool.complete", "reasoning.started", "reasoning.delta", "reasoning.available", "status.update" -> return streamed(params)
                "session.replay_gap" -> return sessionId?.let(AssistantFrame::Gap)
                "groups.changed" -> {
                    val arr = payload.optJSONArray("room_ids")
                    val roomIds = if (arr == null) null else (0 until arr.length()).mapNotNull {
                        (arr.opt(it) as? String)?.takeIf { id -> id.isNotBlank() }
                    }.toSet()
                    return AssistantFrame.GroupsChanged(roomIds)
                }
            }
        }
        return when (val event = GatewayProtocol.parseInbound(frame)) {
            is GatewayEvent.TurnEnded -> AssistantFrame.Completed(event.sessionId, event.outcome, event.text, event.error)
            is GatewayEvent.PromptRequest -> AssistantFrame.Request(event)
            is GatewayEvent.RequestCancelled -> AssistantFrame.Withdrawn(event.sessionId, event.rpcId, null)
            is GatewayEvent.ApprovalCancelled -> AssistantFrame.Withdrawn(event.sessionId, null, event.requestIds)
            else -> null
        }
    }

    private fun parseReply(frame: JSONObject): AssistantFrame.Reply? {
        val id = when (val rawId = frame.opt("id")) {
            is Int -> rawId
            is Number -> rawId.toInt()
            is String -> rawId.toIntOrNull()
            else -> null
        } ?: return null
        frame.optJSONObject("error")?.let { error ->
            return AssistantFrame.Reply(id, errorCode = (error.opt("code") as? Number)?.toInt() ?: -1, errorMessage = text(error, "message"),
                errorData = error.optJSONObject("data"))
        }
        val result = frame.optJSONObject("result") ?: return AssistantFrame.Reply(id)
        val info = result.optJSONObject("info") ?: JSONObject()
        val messages = result.optJSONArray("messages")
        val lastAnswer = lastText(messages, "assistant")
        return AssistantFrame.Reply(
            id,
            sessionId = text(result, "session_id"),
            storedId = text(result, "stored_session_id") ?: text(result, "session_key") ?: text(info, "stored_session_id"),
            running = (result.opt("running") as? Boolean) ?: (info.opt("running") as? Boolean),
            status = text(result, "status") ?: text(info, "status"),
            openRequests = result.optJSONArray("open_requests")?.let { open ->
                (0 until open.length()).mapNotNull { index -> open.optJSONObject(index)?.let(GatewayProtocol::parseInbound) as? GatewayEvent.PromptRequest }
            }.let { open -> if (result.has("prompts")) open.orEmpty() + text(result, "session_id")?.let { GatewayProtocol.parsePrompts(result, it) }.orEmpty() else open },
            generation = int(result, "execution_generation"),
            epoch = text(result, "replay_epoch"),
            inflight = result.optJSONObject("inflight")?.let { text(it, "assistant") },
            lastAnswer = lastAnswer?.first,
            lastQuestion = lastText(messages, "user", before = lastAnswer?.second)?.first,
            newestQuestion = lastText(messages, "user")?.takeIf { it.second > (lastAnswer?.second ?: -1) }?.first,
            attached = result.opt("attached") as? Boolean,
            path = text(result, "path"),
            mime = text(result, "mime"),
            history = messages?.let(::history),
            profiles = result.optJSONArray("profiles")?.let(::profiles),
            asset = (result.opt("data") as? String)?.takeIf { result.opt("found") == true && it.startsWith("data:image/") },
            soul = result.opt("soul") as? String,
            role = text(result, "description"),
            result = result,
            errorMessage = if (result.opt("attached") == false) text(result, "message") ?: "사진을 올리지 못했어요" else null,
        )
    }

    /** The newest [role] row with text, optionally before index [before], with its index. */
    private fun lastText(messages: JSONArray?, role: String, before: Int? = null): Pair<String, Int>? {
        if (messages == null) return null
        for (index in (minOf(before ?: messages.length(), messages.length()) - 1) downTo 0) {
            val row = messages.optJSONObject(index) ?: continue
            if (row.opt("role") != role || unseen(row) || isNotice(row)) continue
            val value = text(row, "text") ?: (row.opt("content") as? String)?.takeIf { it.isNotBlank() } ?: continue
            return value to index
        }
        return null
    }

    /**
     * The favourite models in Hermes's shared UI preferences (`/api/ui-preferences`), in starred order.
     * The value is a JSON array of `provider::model` keys, stored as text.
     */
    fun favourites(preferences: JSONObject): List<AssistantModel> {
        val raw = preferences.optJSONObject("values")?.opt(FAVOURITES_KEY) ?: return emptyList()
        val keys = when (raw) {
            is JSONArray -> raw
            is String -> runCatching { JSONTokener(raw).nextValue() as? JSONArray }.getOrNull()
            else -> null
        } ?: return emptyList()
        return (0 until keys.length()).mapNotNull { (keys.opt(it) as? String)?.let(AssistantModel::parse) }.distinct()
    }

    /** The signed-in providers' models from `/api/model/options`, in the server's order. */
    fun catalog(options: JSONObject): List<CatalogProvider> {
        val providers = options.optJSONArray("providers") ?: return emptyList()
        return (0 until providers.length()).mapNotNull { index ->
            val row = providers.optJSONObject(index) ?: return@mapNotNull null
            val slug = text(row, "slug") ?: return@mapNotNull null
            if (row.opt("authenticated") == false) return@mapNotNull null
            val unavailable = strings(row.optJSONArray("unavailable_models")).toSet()
            val models = strings(row.optJSONArray("models")).filter { it !in unavailable }.distinct()
            if (models.isEmpty()) null else CatalogProvider(slug, text(row, "name") ?: slug, models.map { AssistantModel(slug, it) })
        }
    }

    private fun profiles(rows: JSONArray): List<ProfileRow> = (0 until rows.length()).mapNotNull { index ->
        val row = rows.optJSONObject(index) ?: return@mapNotNull null
        val name = text(row, "name") ?: return@mapNotNull null
        // The name the Bots tab shows, else the profile's display name, else its id.
        val title = row.optJSONObject("ui_meta")?.optJSONObject("hermes-bots")?.let { text(it, "title") } ?: text(row, "display_name")
        val standing = row.optJSONObject("canonical_session")?.let { chat ->
            text(chat, "id")?.let { id ->
                ChatRow(id, title ?: name, text(chat, "preview")?.let(FileRefs::shown)?.let(AssistantMarkdown::plain)?.take(MAX_PREVIEW),
                    (chat.opt("last_active") as? Number)?.toDouble()?.takeIf { it > 0 }, pinned = true, profile = name, defaultProfile = index == 0,
                    kind = ChatKind.BOT)
            }
        }
        ProfileRow(name, title ?: name, own = index == 0, hasAvatar = row.opt("has_avatar") != false, chat = standing)
    }.distinctBy { it.name }

    /**
     * The recent chats of every profile, from the Webapp's own sidebar feed
     * (`/api/profiles/sessions/sidebar`): the same list on every client, whichever chats are open.
     */
    fun sidebar(reply: JSONObject): List<ChatRow>? {
        if (reply.optJSONObject("recents")?.optJSONArray("sessions") == null) return null
        fun slice(name: String, kind: ChatKind) = rows(reply.optJSONObject(name)?.optJSONArray("sessions"), kind)
        return (slice("recents", ChatKind.CHAT) + slice("messaging", ChatKind.MESSAGING) + slice("cron", ChatKind.CRON))
            .distinctBy { it.profile to it.id }
    }

    /** The archived chats of every profile (`/api/profiles/sessions?archived=only`), newest first. */
    fun archived(reply: Any?): List<ChatRow>? =
        (reply as? JSONObject)?.optJSONArray("sessions")?.let { rows(it, ChatKind.CHAT) }?.sortedByDescending { it.lastActiveAt ?: 0.0 }

    const val ARCHIVED_PATH = "/api/profiles/sessions?archived=only&profile=all&limit=200&min_messages=1"

    /** The chats of [profile] with [needle] in what was said or in the title (`/api/sessions/search`). */
    fun searchPath(needle: String, profile: String?): String = "/api/sessions/search?q=" + encoded(needle.take(MAX_NEEDLE)) + "&limit=$MAX_FOUND&exclude_sources=" + NOT_SEARCHED.joinToString(",") +
        profile?.let { "&profile=" + encoded(it) }.orEmpty()

    private fun encoded(text: String) = java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    /** What [searchPath] gave; the words around the hit stand where a row has its last ones. Null is no answer. */
    fun found(reply: Any?): List<ChatRow>? {
        val results = (reply as? JSONObject)?.optJSONArray("results") ?: return null
        return (0 until results.length()).mapNotNull { results.optJSONObject(it) }.flatMap { row ->
            // What a tool returned is no sentence; such a chat is shown as the list shows it.
            val around = text(row, "snippet")?.takeIf { row.opt("role") != "tool" }?.replace(">>>", "")?.replace("<<<", "")
            if (around != null) row.put("preview", around)
            val source = text(row, "source")
            rows(JSONArray().put(row), if (source in NOT_CHATS) ChatKind.MESSAGING else ChatKind.CHAT)
        }.filterNot { it.title?.let(OWN_ERRAND::containsMatchIn) == true }
    }

    private const val MAX_FOUND = 20
    private const val MAX_NEEDLE = 200
    /** Runs nobody talked in, and what a bot said to itself for a group. */
    private val NOT_SEARCHED = listOf("acp", "cron", "kanban", "oneshot", "subagent", "tool", "webhook", "api_server", "bot_room")
    /** How the hidden chats of Discover and read later are called; their results have places of their own. */
    private val OWN_ERRAND = Regex(" · #[0-9a-f]{4}$")

    private fun rows(rows: JSONArray?, kind: ChatKind): List<ChatRow> {
        rows ?: return emptyList()
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = text(row, "id") ?: return@mapNotNull null
            ChatRow(
                id = id,
                title = text(row, "title"),
                preview = text(row, "preview")?.let(FileRefs::shown)?.let(AssistantMarkdown::plain)?.take(MAX_PREVIEW),
                lastActiveAt = ((row.opt("last_active") ?: row.opt("started_at")) as? Number)?.toDouble(),
                // The server's `is_active` only says the chat was used in the last five minutes; whether an
                // answer is being written is known to the app itself (see AssistantController).
                running = false,
                pinned = row.opt("pinned") == true,
                profile = text(row, "profile"),
                defaultProfile = row.opt("is_default_profile") != false,
                kind = kind,
                source = text(row, "source").takeIf { kind == ChatKind.MESSAGING },
                unread = row.opt("unread") == true,
            )
        }
    }

    /**
     * What the Webapp leaves out of its own chat list (`SIDEBAR_EXCLUDED_SOURCES`): editor, cron, kanban,
     * one-shot, subagent and tool runs, and every messaging platform's threads. They are not chats to reopen.
     */
    private val NOT_CHATS = listOf("acp", "cron", "kanban", "oneshot", "subagent", "tool", "telegram", "discord", "slack", "mattermost",
        "matrix", "signal", "whatsapp", "bluebubbles", "photon", "homeassistant", "email", "sms", "webhook", "api_server", "weixin",
        "wecom", "qqbot", "yuanbao", "dingtalk", "feishu")

    /** The messaging slice is everything but cron runs and chats started in an app. */
    private val NOT_MESSAGING = listOf("cron", "acp", "cli", "codex", "desktop", "gateway", "kanban", "local", "oneshot", "tui")

    val SIDEBAR_PATH = "/api/profiles/sessions/sidebar?recents_profile=all&recents_limit=200&cron_limit=50&messaging_limit=100" +
        "&recents_exclude=" + NOT_CHATS.joinToString(",") + "&messaging_exclude=" + NOT_MESSAGING.joinToString(",")

    /** The question another device sent, with its files named under it. */
    private fun asked(payload: JSONObject): String? {
        val refs = payload.optJSONArray("user_attachment_refs")?.let { list -> (0 until list.length()).mapNotNull { list.opt(it) as? String } }.orEmpty()
        return (listOfNotNull(text(payload, "user_text")) + refs).joinToString("\n").takeIf { it.isNotBlank() }
    }

    /** Rows Hermes itself put in a chat (`display_kind`): nobody said them, whoever's place they are in. */
    private val NOTICES = setOf("model_switch", "personality_switch", "process_complete", "async_delegation_complete", "auto_continue", "failed_turn", "plugin_card")
    /** A wake while a process runs, from before the server marked those as hidden. */
    private val HEARTBEAT = Regex("^\\[Background process \\S+ heartbeat #\\d+ ")
    private val PROCESS_NOTICE = Regex("\\[IMPORTANT: Background process [\\s\\S]*]")

    private fun metadata(row: JSONObject): JSONObject? = when (val value = row.opt("display_metadata")) {
        is JSONObject -> value
        // An older server hands it over as text.
        is String -> runCatching { JSONObject(value) }.getOrNull()
        else -> null
    }

    /** A row that is for the model alone: scaffolding, or its own copy of what the chat shows already. */
    private fun unseen(row: JSONObject): Boolean = row.opt("display_kind") == "hidden" || metadata(row)?.opt("model_only") == true ||
        (row.opt("role") == "user" && (text(row, "text") ?: text(row, "content"))?.let(HEARTBEAT::containsMatchIn) == true)

    private fun isNotice(row: JSONObject): Boolean {
        val kind = text(row, "display_kind")
        if (kind != null && kind != "internal_notification") return kind in NOTICES
        return when (metadata(row)?.opt("presentation")) {
            "notice" -> true
            "user" -> false
            else -> kind == null && row.opt("role") == "user" && (text(row, "text") ?: text(row, "content"))?.trim()?.let(PROCESS_NOTICE::matches) == true
        }
    }

    /**
     * A stored transcript as it is shown: what was said, what Hermes itself noted in between, and with a bot's last
     * words of a turn what it did for them (its tool rows and thoughts, which have no row of their own here).
     */
    private fun history(rows: JSONArray): List<HistoryRow> {
        val shown = mutableListOf<HistoryRow>()
        val steps = mutableListOf<WorkStep>()
        var lastWords = -1
        fun endTurn() {
            if (lastWords >= 0 && steps.any { it is ToolUse }) shown[lastWords] = shown[lastWords].copy(work = BotWork(steps.takeLast(MAX_STEPS)))
            steps.clear()
            lastWords = -1
        }
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            if (unseen(row)) continue
            val role = row.opt("role")
            val kind = text(row, "display_kind")
            val at = AssistantClock.normalize(row.opt("timestamp"))
            val said = text(row, "text") ?: text(row, "content")
            when {
                role == "tool" -> text(row, "name")?.let { name ->
                    steps += ToolUse(text(row, "tool_call_id") ?: "row-$index", name, text(row, "context")?.replace(GAPS, " ")?.trim()?.take(MAX_DETAIL), running = false)
                }
                isNotice(row) -> {
                    // What wakes the bot begins a turn of its own.
                    if (role == "user") endTurn()
                    val words = metadata(row)?.let { text(it, "display_text") } ?: said.takeIf { kind == "failed_turn" || kind == "plugin_card" || kind == "model_switch" }
                    shown += HistoryRow(HistoryRole.NOTICE, words?.let(AssistantMarkdown::unmarked).orEmpty().take(MAX_NOTICE), at, kind)
                }
                role == "user" && said != null -> {
                    endTurn()
                    shown += HistoryRow(HistoryRole.USER, FileRefs.shown(said), at)
                    if (kind == "content_refused") shown += HistoryRow(HistoryRole.NOTICE, "", at, kind)
                }
                role == "assistant" -> {
                    (text(row, "reasoning") ?: text(row, "reasoning_content"))?.let { steps += Thought(it.trim().take(MAX_THOUGHT), open = false) }
                    if (said != null) {
                        shown += HistoryRow(HistoryRole.ASSISTANT, said, at)
                        lastWords = shown.lastIndex
                    }
                }
            }
        }
        endTurn()
        return shown
    }

    private val GAPS = Regex("\\s+")
    private const val MAX_STEPS = 200
    private const val MAX_THOUGHT = 2_000
    private const val MAX_NOTICE = 400
    private const val MAX_PREVIEW = 160
    private const val MAX_DETAIL = 400

    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { (array.opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }

    private const val FAVOURITES_KEY = "hermes.desktop.favorite-models"

    private fun text(obj: JSONObject, name: String): String? = (obj.opt(name) as? String)?.takeIf { it.isNotBlank() }

    private fun int(obj: JSONObject, name: String): Int? = (obj.opt(name) as? Number)?.toInt()
}
