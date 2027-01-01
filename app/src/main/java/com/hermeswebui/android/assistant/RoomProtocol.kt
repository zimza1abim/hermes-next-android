package com.hermeswebui.android.assistant

import org.json.JSONArray
import org.json.JSONObject

/** A bot group chat the gateway hosts (`groups.list`). It is not a session: it has its own log. */
data class RoomRow(
    val id: String,
    val name: String,
    val members: List<RoomMember>,
    /** Unix seconds of the room's last change; `groups.list` orders by it. */
    val updatedAt: Double?,
    /** The profile that owns the room, when the server lists every profile's rooms; each call about the room names it. */
    val profile: String? = null,
)

/**
 * A bot in a room. [handle] is what the server reads after an `@`; [name] is what people call it. [remote]
 * marks a bot of another machine: its profile name says nothing about the bots of this server.
 */
data class RoomMember(val id: String, val profile: String?, val name: String, val handle: String? = null, val remote: Boolean = false)

/** What a member is doing right now: waiting for its turn, or answering, maybe in a tool. */
data class RoomWork(val memberId: String, val queued: Boolean, val tool: String?)

/** A file somebody put into a room; without an [id] the server cannot hand it over. */
data class RoomFile(val id: String?, val name: String, val mime: String? = null)

/** One message of a room's log, as the app shows it. Notices and driver events are not messages. */
data class RoomMessage(
    val seq: Long,
    val eventId: String,
    /** The bot's member id; null for the user's own (and scheduled) posts. */
    val memberId: String?,
    /** The name shown above a bot's words. */
    val author: String?,
    val text: String,
    val createdAt: Double?,
    /** What went with it, from the Desktop. */
    val files: List<RoomFile> = emptyList(),
) {
    val mine: Boolean get() = memberId == null
}

/** One `groups.log` page: the messages after the cursor, the new cursor, and whether more pages follow. */
data class RoomLogPage(
    val events: List<RoomEvent>,
    val cursor: Long,
    val hasMore: Boolean,
    val epoch: Long?,
    /** Non-null when the latest discussion activity event in this page paused at its cap. */
    val pausedDiscussionEventId: String? = null,
)

/** A pending tool-approval request surfaced by `groups.state` (`driver_status.pending_actions`). */
data class RoomApprovalAction(
    val memberId: String,
    val taskId: String,
    val executionGeneration: Int,
    val requestId: String,
    val command: String?,
    val description: String?,
    val toolName: String?,
    val choices: List<String>,
)

/** A retryable indeterminate task surfaced by `groups.state` (`driver_status.pending_actions`). */
data class RoomRetryAction(
    val memberId: String?,
    val taskId: String,
    val executionGeneration: Int?,
    val label: String?,
)

/** Parsed `groups.state` summary used for A7 (read-only members) and F2-1 (stop/continue/retry/approve). */
data class RoomDriverState(
    val changeEvents: Boolean = false,
    val working: Boolean = false,
    val blocked: Boolean = false,
    val members: List<RoomMember> = emptyList(),
    val approvals: List<RoomApprovalAction> = emptyList(),
    val retries: List<RoomRetryAction> = emptyList(),
    val work: List<RoomWork> = emptyList(),
)

/** A log event reduced to what ordering needs; [message] is null for events that are not shown. */
data class RoomEvent(val seq: Long, val message: RoomMessage?, val at: Double? = null)

/**
 * The gateway's room methods (`groups.*`), the same ones the Desktop's Bots roster uses. Pure: requests in,
 * parsed replies out. Room text can come from another machine, so it is shown as text only.
 */
object RoomProtocol {
    const val PAGE = 100

    /** A call's params; [profile] names the owning profile of a room that is not the server's own. */
    private fun about(profile: String?): JSONObject = JSONObject().apply { if (profile != null) put("profile", profile) }

    private fun about(roomId: String, profile: String?): JSONObject = about(profile).put("room_id", roomId)

    fun capabilities(id: Int, profile: String? = null): String = call(id, "groups.capabilities", about(profile))

    fun state(id: Int, roomId: String, profile: String? = null): String = call(id, "groups.state", about(roomId, profile))

    fun changeEvents(result: JSONObject?): Boolean = result?.opt("change_events") == true

    /** One profile's rooms: the server's own, or [profile]'s. */
    fun list(id: Int, offset: Int, profile: String? = null): String =
        call(id, "groups.list", about(profile).put("limit", PAGE).put("offset", offset))

    /** The rooms of every profile the server serves. A server from before it had this refuses the call. */
    fun listAll(id: Int, offset: Int): String = call(id, "groups.list_all", JSONObject().put("limit", PAGE).put("offset", offset))

    /** The profiles a [listAll] reply could not read: their rooms are missing from it, not gone. */
    fun unreadProfiles(result: JSONObject?): Set<String> {
        val rows = result?.optJSONArray("unread_profiles") ?: return emptySet()
        return (0 until rows.length()).mapNotNull { rows.opt(it) as? String }.toSet()
    }

    fun log(id: Int, roomId: String, sinceSeq: Long, profile: String? = null): String =
        call(id, "groups.log", about(roomId, profile).put("since_seq", sinceSeq).put("limit", PAGE))

    /** The params that ask for one file of a message. */
    fun attachment(roomId: String, eventId: String, attachmentId: String, profile: String? = null): JSONObject =
        about(roomId, profile).put("event_id", eventId).put("attachment_id", attachmentId)

    /** The file such a call is answered with. */
    fun attachmentBytes(result: JSONObject?): ByteArray? =
        result?.let { text(it, "data_base64") }?.let { runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull() }

    /**
     * Appends the user's message. [eventId] is the idempotency key: resending the same id after a lost
     * reply never posts twice. A new message starts its own thread, named after itself, as on Desktop.
     */
    /** [files] are the manifests of what was uploaded for it, see [manifest]. */
    internal fun send(id: Int, roomId: String, eventId: String, text: String, profile: String? = null, files: List<String> = emptyList()): String =
        call(id, "groups.send", about(roomId, profile).put("event_id", eventId)
            .put("payload", JSONObject().put("text", text).put("attachments", RoomUploads.array(files)).put("thread_id", eventId)))

    internal fun upload(roomId: String, uploadId: String, file: RoomFileBytes, profile: String?): JSONObject = about(roomId, profile)
        .put("upload_id", uploadId).put("kind", RoomUploads.kind(file.mime)).put("name", file.name).put("mime", file.mime).put("data_base64", file.base64)

    /** What a message says of an uploaded file: of the receipt only these, for the server takes no others. */
    internal fun manifest(receipt: JSONObject): String? {
        val fields = listOf("attachment_id", "kind", "name", "mime", "size")
        if (fields.any { receipt.isNull(it) }) return null
        return JSONObject().apply { fields.forEach { put(it, receipt.get(it)) } }.toString()
    }

    /** How many bots a group takes. */
    val SIZE = 2..6

    /** A new group of [bots]. The phone picks [roomId], so a create whose reply is lost shows up in the list and is not made twice. */
    fun create(id: Int, roomId: String, name: String, bots: List<ProfileRow>): String =
        call(id, "groups.create", JSONObject().put("room_id", roomId).put("name", name).put("members", JSONArray(newMembers(bots))))

    /**
     * [bots] as members, the way Desktop seats them: the profile is the id and the handle, except that the
     * unnamed default profile answers to `hermes`. The name goes along, so other apps can show it too.
     */
    fun newMembers(bots: List<ProfileRow>): List<JSONObject> = bots.map { bot ->
        val hermes = bot.name.equals("default", ignoreCase = true) && bots.none { it.name.equals("hermes", ignoreCase = true) }
        JSONObject().put("member_id", bot.name).put("profile", bot.name).put("handle", if (hermes) "hermes" else bot.name)
            .put("target", JSONObject().put("kind", "local").put("profile", bot.name))
            .apply { if (bot.title.isNotBlank() && bot.title != bot.name) put("display_name", bot.title.trim().take(MAX_NAME)) }
    }

    fun rename(id: Int, roomId: String, eventId: String, name: String, profile: String? = null): String =
        call(id, "groups.rename", about(roomId, profile).put("event_id", eventId).put("name", name))

    /** The profiles a new group can have, from `groups.capabilities`; null when the server does not say. */
    fun seatable(result: JSONObject?): Set<String>? =
        result?.optJSONArray("seatable_profiles")?.let { rows -> (0 until rows.length()).mapNotNull { rows.opt(it) as? String }.toSet() }

    fun stop(id: Int, roomId: String, cancelId: String, profile: String? = null): String =
        call(id, "groups.stop", about(roomId, profile).put("cancel_id", cancelId))

    fun continueDiscussion(id: Int, roomId: String, discussionEventId: String, profile: String? = null): String =
        call(id, "groups.continue", about(roomId, profile).put("discussion_event_id", discussionEventId))

    fun retryTask(id: Int, roomId: String, taskId: String, memberId: String? = null, executionGeneration: Int? = null, profile: String? = null): String =
        call(id, "groups.retry", about(roomId, profile).put("task_id", taskId).apply {
            if (!memberId.isNullOrBlank()) put("member_id", memberId)
            if (executionGeneration != null) put("execution_generation", executionGeneration)
        })

    /** The shortest allowance among [choices]; null when only one without an end is offered, which nobody asked for here. */
    fun allowance(choices: List<String>): String? = if (choices.isEmpty()) "once" else listOf("once", "session").firstOrNull { it in choices }

    fun approveTask(
        id: Int,
        roomId: String,
        memberId: String,
        taskId: String,
        executionGeneration: Int,
        choice: String,
        requestId: String,
        profile: String? = null,
    ): String = call(
        id,
        "groups.approve",
        about(roomId, profile)
            .put("member_id", memberId)
            .put("task_id", taskId)
            .put("execution_generation", executionGeneration)
            .put("choice", choice)
            .put("request_id", requestId),
    )

    fun parseState(result: JSONObject?): RoomDriverState {
        if (result == null) return RoomDriverState()
        val roomMembers = members(result.optJSONObject("room")?.optJSONArray("members"))
        val driverStatus = result.optJSONObject("driver_status")
        val actions = driverStatus?.optJSONArray("pending_actions")
        val approvals = mutableListOf<RoomApprovalAction>()
        val retries = mutableListOf<RoomRetryAction>()
        if (actions != null) {
            for (i in 0 until actions.length()) {
                val item = actions.optJSONObject(i) ?: continue
                val kind = text(item, "kind") ?: text(item, "action") ?: text(item, "type")
                val requestId = text(item, "request_id")
                val taskId = text(item, "task_id")
                val memberId = text(item, "member_id")
                val gen = (item.opt("execution_generation") as? Number)?.toInt()
                when {
                    (kind == "approval" || requestId != null) && requestId != null && memberId != null && taskId != null -> {
                        // The driver puts what would run, and the choices, in an object of their own.
                        val asked = item.optJSONObject("approval") ?: item
                        val choicesArr = asked.optJSONArray("choices") ?: item.optJSONArray("choices")
                        val choices = if (choicesArr != null) {
                            (0 until choicesArr.length()).mapNotNull { idx -> (choicesArr.opt(idx) as? String)?.takeIf { it.isNotBlank() } }
                        } else emptyList()
                        approvals += RoomApprovalAction(
                            memberId = memberId,
                            taskId = taskId,
                            executionGeneration = gen ?: 0,
                            requestId = requestId,
                            command = text(asked, "command"),
                            description = text(asked, "description") ?: text(asked, "prompt"),
                            toolName = text(asked, "tool_name") ?: text(asked, "tool"),
                            choices = choices.ifEmpty { listOf("once", "deny") },
                        )
                    }
                    kind == "retry" && taskId != null -> {
                        retries += RoomRetryAction(
                            memberId = memberId,
                            taskId = taskId,
                            executionGeneration = gen,
                            label = text(item, "summary") ?: text(item, "reason") ?: text(item, "member_name"),
                        )
                    }
                }
            }
        }
        return RoomDriverState(
            changeEvents = changeEvents(result),
            working = driverStatus?.opt("working") == true,
            blocked = driverStatus?.opt("blocked") == true,
            members = roomMembers,
            approvals = approvals,
            retries = retries,
            work = work(driverStatus?.optJSONArray("member_activity")),
        )
    }

    private fun work(rows: JSONArray?): List<RoomWork> {
        rows ?: return emptyList()
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            RoomWork(text(row, "member_id") ?: return@mapNotNull null, queued = row.opt("status") == "queued", tool = text(row, "tool"))
        }.distinctBy { it.memberId }
    }

    private fun call(id: Int, method: String, params: JSONObject): String =
        JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params).toString()

    /** Whether a group driver runs on the server: without one a message would never be answered. */
    fun driver(result: JSONObject?): Boolean = result?.opt("driver") == true

    /** One `groups.list` page and the next offset (null at the end); null when the reply cannot be read. */
    fun rooms(result: JSONObject?): Pair<List<RoomRow>, Int?>? {
        val rows = result?.optJSONArray("rooms") ?: return null
        val rooms = (0 until rows.length()).mapNotNull { index ->
            room(rows.optJSONObject(index))
        }
        val next = (result.opt("next_offset") as? Number)?.toInt()
        return rooms to next
    }

    /** One room; null when it has no id, or is disbanded: that one is over, and Desktop's list leaves it out too. */
    fun room(row: JSONObject?): RoomRow? {
        val id = row?.let { text(it, "room_id") } ?: return null
        if ((row.opt("disbanded_at") as? Number) != null) return null
        return RoomRow(id, text(row, "name") ?: "그룹 대화", members(row.optJSONArray("members")), (row.opt("updated_at") as? Number)?.toDouble(),
            profile = text(row, "profile"))
    }

    private fun members(rows: JSONArray?): List<RoomMember> {
        rows ?: return emptyList()
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = text(row, "member_id") ?: return@mapNotNull null
            RoomMember(id, text(row, "profile"), text(row, "display_name") ?: text(row, "handle") ?: text(row, "profile") ?: id,
                handle = text(row, "handle"), remote = row.optJSONObject("target")?.opt("kind") == "peer")
        }
    }

    /** A `groups.log` page; null when the reply cannot be read. [members] name the bots by their member id. */
    fun logPage(result: JSONObject?, members: List<RoomMember>): RoomLogPage? {
        val rows = result?.optJSONArray("events") ?: return null
        val cursor = (result.opt("cursor") as? Number)?.toLong() ?: return null
        var pausedDiscussionId: String? = null
        val events = (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val seq = (row.opt("seq") as? Number)?.toLong() ?: return@mapNotNull null
            val kind = text(row, "kind")
            if (kind == "room.activity") {
                val payload = row.optJSONObject("payload")
                val status = payload?.let { text(it, "status") }
                val discussionId = payload?.let { text(it, "discussion_event_id") }
                // "bounded" is the round limit; the server takes a Continue for it.
                pausedDiscussionId = if ((status == "bounded" || status == "paused") && discussionId != null) discussionId else null
            } else if (kind in MESSAGE_KINDS || kind in DISCUSSION_ENDS) {
                pausedDiscussionId = null
            }
            RoomEvent(seq, message(row, seq, members), (row.opt("created_at") as? Number)?.toDouble())
        }
        return RoomLogPage(events, cursor, result.opt("has_more") == true, (result.optJSONObject("authority")?.opt("epoch") as? Number)?.toLong(), pausedDiscussionId)
    }

    private fun message(row: JSONObject, seq: Long, members: List<RoomMember>): RoomMessage? {
        if (text(row, "kind") !in MESSAGE_KINDS) return null
        val payload = row.optJSONObject("payload") ?: return null
        val files = payload.optJSONArray("attachments")?.let { list -> (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let { file -> text(file, "name")?.let { RoomFile(text(file, "attachment_id"), it, text(file, "mime")) } } } }.orEmpty()
        val body = text(payload, "text") ?: text(payload, "content") ?: if (files.isEmpty()) return null else ""
        val actor = row.optJSONObject("actor")
        // Everything a member did not write is the user's side (this phone, Desktop, or a scheduled post).
        val memberId = actor?.takeIf { it.opt("kind") == "member" }?.let { text(it, "id") }
        val author = memberId?.let { id ->
            text(actor, "display_name") ?: members.firstOrNull { it.id == id }?.name ?: text(actor, "profile") ?: id
        }
        return RoomMessage(seq, text(row, "event_id") ?: "seq-$seq", memberId, author, body, (row.opt("created_at") as? Number)?.toDouble(), files)
    }

    /**
     * The events of a page that continue [cursor] without a hole. The log is append-only with one seq per
     * event, so an event already held is skipped and a gap refuses the page (null): the view is always a
     * prefix of the room log, as Desktop's `roomLogPageAfter` keeps it.
     */
    fun after(cursor: Long, events: List<RoomEvent>): List<RoomEvent>? {
        val fresh = events.filter { it.seq > cursor }.sortedBy { it.seq }
        return fresh.takeIf { list -> list.withIndex().all { (index, event) -> event.seq == cursor + index + 1 } }
    }

    /**
     * What a `groups.send` reply says about message [eventId]: delivered only with a receipt naming this
     * message (and `accepted` true when present); refused only when the server proves nothing was posted
     * (`admitted: false`); anything else is unconfirmed and is retried with the same id.
     */
    fun sendOutcome(reply: AssistantFrame.Reply, eventId: String): SendOutcome = when {
        !reply.ok -> if (reply.errorData?.opt("admitted") == false) SendOutcome.REFUSED else SendOutcome.UNCONFIRMED
        reply.result?.let { it.opt("client_event_id") == eventId && (!it.has("accepted") || it.opt("accepted") == true) } == true -> SendOutcome.DELIVERED
        else -> SendOutcome.UNCONFIRMED
    }

    enum class SendOutcome { DELIVERED, REFUSED, UNCONFIRMED }

    /** The room as a row of the chats list. [faces] are its bots as this app names them. */
    fun row(room: RoomRow, faces: List<RoomFace> = emptyList(), pinned: Boolean = false, unread: Boolean = false, speaker: String? = null): ChatRow = ChatRow(
        id = room.id,
        title = room.name,
        preview = (faces.map { it.name }.ifEmpty { room.members.map { it.name } }).joinToString(", ").takeIf { it.isNotEmpty() },
        lastActiveAt = room.updatedAt,
        pinned = pinned,
        kind = ChatKind.ROOM,
        unread = unread,
        faces = speakerFirst(faces, speaker),
    )

    /** The longest group or bot name the server takes. */
    const val MAX_NAME = 200
    private val MESSAGE_KINDS = setOf("message", "message.user", "message.member")
    /** Events after which a paused discussion can no longer be continued. */
    private val DISCUSSION_ENDS = setOf("room.continued", "room.stop_requested", "room.members_changed")

    private fun text(row: JSONObject, key: String): String? = (row.opt(key) as? String)?.takeIf { it.isNotBlank() }
}
