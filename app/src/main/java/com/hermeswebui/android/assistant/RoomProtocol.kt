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
)

data class RoomMember(val id: String, val profile: String?, val name: String)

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
)

/** A log event reduced to what ordering needs; [message] is null for events that are not shown. */
data class RoomEvent(val seq: Long, val message: RoomMessage?)

/**
 * The gateway's room methods (`groups.*`), the same ones the Desktop's Bots roster uses. Pure: requests in,
 * parsed replies out. Room text can come from another machine, so it is shown as text only.
 */
object RoomProtocol {
    const val PAGE = 100

    fun capabilities(id: Int): String = call(id, "groups.capabilities", JSONObject())

    fun state(id: Int, roomId: String): String = call(id, "groups.state", JSONObject().put("room_id", roomId))

    fun changeEvents(result: JSONObject?): Boolean = result?.opt("change_events") == true

    fun list(id: Int, offset: Int): String = call(id, "groups.list", JSONObject().put("limit", PAGE).put("offset", offset))

    fun log(id: Int, roomId: String, sinceSeq: Long): String =
        call(id, "groups.log", JSONObject().put("room_id", roomId).put("since_seq", sinceSeq).put("limit", PAGE))

    /**
     * Appends the user's message. [eventId] is the idempotency key: resending the same id after a lost
     * reply never posts twice. A new message starts its own thread, named after itself, as on Desktop.
     */
    fun send(id: Int, roomId: String, eventId: String, text: String): String =
        call(id, "groups.send", JSONObject().put("room_id", roomId).put("event_id", eventId)
            .put("payload", JSONObject().put("text", text).put("attachments", JSONArray()).put("thread_id", eventId)))

    fun stop(id: Int, roomId: String, cancelId: String): String =
        call(id, "groups.stop", JSONObject().put("room_id", roomId).put("cancel_id", cancelId))

    fun continueDiscussion(id: Int, roomId: String, discussionEventId: String): String =
        call(id, "groups.continue", JSONObject().put("room_id", roomId).put("discussion_event_id", discussionEventId))

    fun retryTask(id: Int, roomId: String, taskId: String, memberId: String? = null, executionGeneration: Int? = null): String =
        call(id, "groups.retry", JSONObject().put("room_id", roomId).put("task_id", taskId).apply {
            if (!memberId.isNullOrBlank()) put("member_id", memberId)
            if (executionGeneration != null) put("execution_generation", executionGeneration)
        })

    fun approveTask(
        id: Int,
        roomId: String,
        memberId: String,
        taskId: String,
        executionGeneration: Int,
        choice: String,
        requestId: String,
    ): String = call(
        id,
        "groups.approve",
        JSONObject()
            .put("room_id", roomId)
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
                        val choicesArr = item.optJSONArray("choices")
                        val choices = if (choicesArr != null) {
                            (0 until choicesArr.length()).mapNotNull { idx -> (choicesArr.opt(idx) as? String)?.takeIf { it.isNotBlank() } }
                        } else emptyList()
                        approvals += RoomApprovalAction(
                            memberId = memberId,
                            taskId = taskId,
                            executionGeneration = gen ?: 0,
                            requestId = requestId,
                            command = text(item, "command"),
                            description = text(item, "description") ?: text(item, "prompt"),
                            toolName = text(item, "tool_name") ?: text(item, "tool"),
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
        )
    }

    private fun call(id: Int, method: String, params: JSONObject): String =
        JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params).toString()

    /** Whether a group driver runs on the server: without one a message would never be answered. */
    fun driver(result: JSONObject?): Boolean = result?.opt("driver") == true

    /** One `groups.list` page and the next offset (null at the end); null when the reply cannot be read. */
    fun rooms(result: JSONObject?): Pair<List<RoomRow>, Int?>? {
        val rows = result?.optJSONArray("rooms") ?: return null
        val rooms = (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = text(row, "room_id") ?: return@mapNotNull null
            // A disbanded room is over; the list leaves it out as Desktop does.
            if ((row.opt("disbanded_at") as? Number) != null) return@mapNotNull null
            RoomRow(id, text(row, "name") ?: "그룹 대화", members(row.optJSONArray("members")), (row.opt("updated_at") as? Number)?.toDouble())
        }
        val next = (result.opt("next_offset") as? Number)?.toInt()
        return rooms to next
    }

    private fun members(rows: JSONArray?): List<RoomMember> {
        rows ?: return emptyList()
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = text(row, "member_id") ?: return@mapNotNull null
            RoomMember(id, text(row, "profile"), text(row, "display_name") ?: text(row, "handle") ?: text(row, "profile") ?: id)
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
                pausedDiscussionId = if (status == "paused" && discussionId != null) discussionId else null
            } else if (kind in MESSAGE_KINDS) {
                pausedDiscussionId = null
            }
            RoomEvent(seq, message(row, seq, members))
        }
        return RoomLogPage(events, cursor, result.opt("has_more") == true, (result.optJSONObject("authority")?.opt("epoch") as? Number)?.toLong(), pausedDiscussionId)
    }

    private fun message(row: JSONObject, seq: Long, members: List<RoomMember>): RoomMessage? {
        if (text(row, "kind") !in MESSAGE_KINDS) return null
        val payload = row.optJSONObject("payload") ?: return null
        val body = text(payload, "text") ?: text(payload, "content") ?: return null
        val actor = row.optJSONObject("actor")
        // Everything a member did not write is the user's side (this phone, Desktop, or a scheduled post).
        val memberId = actor?.takeIf { it.opt("kind") == "member" }?.let { text(it, "id") }
        val author = memberId?.let { id ->
            text(actor, "display_name") ?: members.firstOrNull { it.id == id }?.name ?: text(actor, "profile") ?: id
        }
        return RoomMessage(seq, text(row, "event_id") ?: "seq-$seq", memberId, author, body, (row.opt("created_at") as? Number)?.toDouble())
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

    /** The room as a row of the chats list. */
    fun row(room: RoomRow): ChatRow = ChatRow(
        id = room.id,
        title = room.name,
        preview = room.members.joinToString(", ") { it.name }.takeIf { it.isNotEmpty() },
        lastActiveAt = room.updatedAt,
        kind = ChatKind.ROOM,
    )

    private val MESSAGE_KINDS = setOf("message", "message.user", "message.member")

    private fun text(row: JSONObject, key: String): String? = (row.opt(key) as? String)?.takeIf { it.isNotBlank() }
}
