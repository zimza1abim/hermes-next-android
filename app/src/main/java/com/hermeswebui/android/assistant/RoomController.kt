package com.hermeswebui.android.assistant

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import com.hermeswebui.android.data.SettingsRepository
import com.hermeswebui.android.webapp.GatewayMonitorMachine
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A message this phone sent that the room log does not show yet. */
data class RoomOutgoing(val eventId: String, val roomId: String, val text: String, val sending: Boolean)

/** The open room: its log as far as it was read, from seq 1 without a hole. */
data class RoomView(
    val room: RoomRow,
    val messages: List<RoomMessage> = emptyList(),
    val cursor: Long = 0,
    val epoch: Long? = null,
    /** The first read has not answered yet. */
    val loading: Boolean = true,
    /** Latest `groups.state` snapshot (A7 read-only members + F2-1 working/approvals/retries). */
    val driverState: RoomDriverState = RoomDriverState(),
    /** Latest paused discussion id from `room.activity` events (for `groups.continue`). */
    val pausedDiscussionEventId: String? = null,
)

data class RoomState(
    val link: AssistantLink = AssistantLink.Idle,
    /** Whether the server runs a group driver; null until `groups.capabilities` answered. */
    val driver: Boolean? = null,
    val rooms: List<RoomRow> = emptyList(),
    val open: RoomView? = null,
    val outgoing: List<RoomOutgoing> = emptyList(),
    val notice: String? = null,
) {
    /** The open room's messages still on their way, oldest first. */
    val pending: List<RoomOutgoing> get() = open?.let { view -> outgoing.filter { it.roomId == view.room.id } }.orEmpty()
}

/**
 * The bot group chats (gateway rooms) on their own gateway socket, apart from the chat socket so a room
 * never disturbs a running answer. The list is read every 10 s while the chats screen is shown, the open
 * room's log every 2 s, as Desktop does. Main thread only.
 */
class RoomController private constructor(context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val repository = SettingsRepository(context)
    private val socket = AssistantSocket(handler, { repository.getSettings("", "").serverUrl }, ::onLink)
    private val _state = MutableStateFlow(RoomState())
    val state: StateFlow<RoomState> = _state
    /** The open room's unsent text. */
    val draft = MutableStateFlow("")

    private var gen = 0
    private var attempt = 0
    private var shown = false
    private var nextId = 1
    private val calls = mutableMapOf<Int, Call>()
    private val sendTimeouts = mutableMapOf<String, Runnable>()
    /** Whether the server confirmed `groups.changed` broadcasts via `groups.state.change_events`. */
    private var pushEvents = false
    /** Rooms of a `groups.list` read that has more pages. */
    private val listed = mutableListOf<RoomRow>()

    private sealed interface Call {
        data object Capabilities : Call
        data class State(val roomId: String) : Call
        data class List(val offset: Int) : Call
        data class Log(val roomId: String, val since: Long) : Call
        data class Send(val eventId: String) : Call
        data class Stop(val roomId: String) : Call
        data class Continue(val roomId: String) : Call
        data class RetryTask(val roomId: String, val taskId: String) : Call
        data class ApproveTask(val roomId: String, val requestId: String) : Call
    }

    init {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        runCatching {
            connectivity?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var current: Network? = null

                override fun onAvailable(net: Network) {
                    val previous = current
                    current = net
                    if (previous != null && previous != net) {
                        handler.post {
                            if (shown || _state.value.outgoing.any { it.sending }) connect()
                        }
                    }
                }
            })
        }
    }

    private val listPoll = object : Runnable {
        override fun run() {
            readList()
            handler.postDelayed(this, pollIntervalMs(pushEvents, isLog = false))
        }
    }
    private val logPoll = object : Runnable {
        override fun run() {
            readLog()
            handler.postDelayed(this, pollIntervalMs(pushEvents, isLog = true))
        }
    }

    /** The chats screen is on screen: the socket is up and the list stays current only meanwhile. */
    fun show(on: Boolean) {
        if (on == shown) return
        shown = on
        if (on) connect() else {
            handler.removeCallbacks(listPoll)
            handler.removeCallbacks(logPoll)
            // A message still on its way is not dropped: the socket stays until its reply came.
            if (_state.value.outgoing.none { it.sending }) disconnect()
        }
    }

    fun refresh() {
        if (_state.value.link == AssistantLink.Ready) readList() else retry()
    }

    fun retry() {
        val link = _state.value.link
        if (link is AssistantLink.Backoff || link == AssistantLink.SignedOut || link == AssistantLink.Unsupported || link == AssistantLink.Idle) connect()
    }

    fun open(roomId: String): Boolean {
        val room = _state.value.rooms.firstOrNull { it.id == roomId } ?: return false
        if (_state.value.open?.room?.id != roomId) {
            draft.value = ""
            update { it.copy(open = RoomView(room)) }
        }
        handler.removeCallbacks(logPoll)
        handler.post(logPoll)
        readState(roomId)
        return true
    }

    fun close() {
        handler.removeCallbacks(logPoll)
        update { it.copy(open = null) }
    }

    fun noticeShown() = update { it.copy(notice = null) }

    /** Cancels queued or running work in the open room (`groups.stop`). */
    fun stopRoom() {
        val roomId = _state.value.open?.room?.id ?: return
        if (_state.value.link != AssistantLink.Ready) {
            update { it.copy(notice = "서버에 연결되어 있지 않아 멈출 수 없어요") }
            return
        }
        val cancelId = UUID.randomUUID().toString()
        if (!sendCall(Call.Stop(roomId)) { RoomProtocol.stop(it, roomId, cancelId) }) {
            update { it.copy(notice = "작업을 멈추지 못했어요") }
        }
    }

    /** Continues a paused discussion in the open room (`groups.continue`). */
    fun continueDiscussion() {
        val view = _state.value.open ?: return
        val discussionId = view.pausedDiscussionEventId ?: return
        if (_state.value.link != AssistantLink.Ready) {
            update { it.copy(notice = "서버에 연결되어 있지 않아 이어갈 수 없어요") }
            return
        }
        if (!sendCall(Call.Continue(view.room.id)) { RoomProtocol.continueDiscussion(it, view.room.id, discussionId) }) {
            update { it.copy(notice = "대화를 이어가지 못했어요") }
        }
    }

    /** Retries an indeterminate room task (`groups.retry`). */
    fun retryTask(action: RoomRetryAction) {
        val roomId = _state.value.open?.room?.id ?: return
        if (_state.value.link != AssistantLink.Ready) {
            update { it.copy(notice = "서버에 연결되어 있지 않아 다시 시도할 수 없어요") }
            return
        }
        if (!sendCall(Call.RetryTask(roomId, action.taskId)) {
                RoomProtocol.retryTask(it, roomId, action.taskId, action.memberId, action.executionGeneration)
            }
        ) {
            update { it.copy(notice = "다시 시도하지 못했어요") }
        }
    }

    /** Resolves a pending member approval (`groups.approve`). */
    fun approveTask(action: RoomApprovalAction, allow: Boolean) {
        val roomId = _state.value.open?.room?.id ?: return
        if (_state.value.link != AssistantLink.Ready) {
            update { it.copy(notice = "서버에 연결되어 있지 않아 승인 응답을 보낼 수 없어요") }
            return
        }
        val choice = if (allow) {
            action.choices.firstOrNull { it == "once" } ?: action.choices.firstOrNull { it != "deny" } ?: "once"
        } else {
            action.choices.firstOrNull { it == "deny" } ?: "deny"
        }
        if (!sendCall(Call.ApproveTask(roomId, action.requestId)) {
                RoomProtocol.approveTask(it, roomId, action.memberId, action.taskId, action.executionGeneration, choice, action.requestId)
            }
        ) {
            update { it.copy(notice = "승인 응답을 보내지 못했어요") }
        }
    }

    /** Sends the draft to the open room. One message at a time, as Desktop keeps one per room. */
    fun send() {
        val view = _state.value.open ?: return
        val text = draft.value.trim()
        if (text.isEmpty() || _state.value.pending.isNotEmpty() || _state.value.driver == false) return
        val outgoing = RoomOutgoing(UUID.randomUUID().toString(), view.room.id, text, sending = false)
        draft.value = ""
        update { it.copy(outgoing = it.outgoing + outgoing) }
        transmit(outgoing)
    }

    /** Sends an unconfirmed message again with its own id: the server posts it at most once. */
    fun resend(eventId: String) {
        val outgoing = _state.value.outgoing.firstOrNull { it.eventId == eventId && !it.sending } ?: return
        transmit(outgoing)
    }

    /** Takes an unconfirmed message back into the field. It may still have been posted; the log will show it. */
    fun withdraw(eventId: String) {
        val outgoing = _state.value.outgoing.firstOrNull { it.eventId == eventId && !it.sending } ?: return
        update { it.copy(outgoing = it.outgoing - outgoing) }
        if (draft.value.isBlank()) draft.value = outgoing.text
    }

    private fun transmit(outgoing: RoomOutgoing) {
        setSending(outgoing.eventId, true)
        if (_state.value.link != AssistantLink.Ready) {
            // Sent once the socket is up again.
            setSending(outgoing.eventId, false)
            retry()
            return
        }
        val id = call(Call.Send(outgoing.eventId))
        if (!socket.send(gen, RoomProtocol.send(id, outgoing.roomId, outgoing.eventId, outgoing.text))) {
            calls.remove(id)
            setSending(outgoing.eventId, false)
            return
        }
        // No reply in time: the message may have been posted, so it waits for Retry with the same id.
        cancelSendTimeout(outgoing.eventId)
        val timeout = Runnable {
            sendTimeouts.remove(outgoing.eventId)
            if (calls.remove(id) != null) setSending(outgoing.eventId, false)
        }
        sendTimeouts[outgoing.eventId] = timeout
        handler.postDelayed(timeout, SEND_TIMEOUT_MS)
    }

    private fun cancelSendTimeout(eventId: String) {
        sendTimeouts.remove(eventId)?.let(handler::removeCallbacks)
    }

    private fun cancelAllSendTimeouts() {
        sendTimeouts.values.forEach(handler::removeCallbacks)
        sendTimeouts.clear()
    }

    private fun setSending(eventId: String, sending: Boolean) =
        update { state -> state.copy(outgoing = state.outgoing.map { if (it.eventId == eventId) it.copy(sending = sending) else it }) }

    private fun connect() {
        socket.close(gen)
        gen++
        update { it.copy(link = AssistantLink.Minting(attempt)) }
        socket.mint(gen)
    }

    private fun disconnect() {
        socket.close(gen)
        gen++
        calls.clear()
        cancelAllSendTimeouts()
        pushEvents = false
        attempt = 0
        update { it.copy(link = AssistantLink.Idle) }
    }

    private fun onLink(input: AssistantInput) {
        if (input !is AssistantInput.LinkInput || input.gen != gen) return
        when (input) {
            is AssistantInput.Ticket -> when {
                input.result.signedOut -> update { it.copy(link = AssistantLink.SignedOut) }
                input.result.unsupported -> update { it.copy(link = AssistantLink.Unsupported) }
                input.result.ticket != null -> {
                    update { it.copy(link = AssistantLink.Connecting(attempt)) }
                    socket.dial(gen, input.result.ticket)
                }
                else -> backoff()
            }
            is AssistantInput.Opened -> update { it.copy(link = AssistantLink.Attaching(attempt)) }
            is AssistantInput.Received -> received(input.frame)
            is AssistantInput.Closed -> backoff()
            is AssistantInput.RetryDue -> if (shown || _state.value.outgoing.any { it.sending }) {
                attempt++
                connect()
            } else {
                disconnect()
            }
        }
    }

    private fun backoff() {
        calls.clear()
        listed.clear()
        cancelAllSendTimeouts()
        pushEvents = false
        // A message whose reply was lost with the socket is unconfirmed, never resent on its own.
        update { state -> state.copy(link = if (shown) AssistantLink.Backoff(attempt) else AssistantLink.Idle, outgoing = state.outgoing.map { it.copy(sending = false) }) }
        if (shown) {
            socket.retryAfter(gen, GatewayMonitorMachine.retryDelayMs(attempt))
        } else {
            socket.close(gen)
            gen++
            attempt = 0
        }
    }

    private fun received(frame: AssistantFrame) {
        when (frame) {
            is AssistantFrame.Ready -> {
                attempt = 0
                pushEvents = false
                update { it.copy(link = AssistantLink.Ready) }
                sendCall(Call.Capabilities) { RoomProtocol.capabilities(it) }
                if (shown) {
                    handler.removeCallbacks(listPoll)
                    handler.post(listPoll)
                    _state.value.open?.let { view ->
                        readState(view.room.id)
                        handler.removeCallbacks(logPoll)
                        handler.post(logPoll)
                    }
                } else if (_state.value.outgoing.none { it.sending }) disconnect()
            }
            is AssistantFrame.GroupsChanged -> {
                if (!shown) return
                pushEvents = true
                readList()
                val openId = _state.value.open?.room?.id
                if (openId != null && (frame.roomIds == null || openId in frame.roomIds)) {
                    readState(openId)
                    readLog()
                }
            }
            is AssistantFrame.WindowRequest -> socket.send(gen, AssistantProtocol.notShown(frame.rpcId))
            is AssistantFrame.Reply -> reply(frame)
            else -> Unit
        }
    }

    private fun reply(reply: AssistantFrame.Reply) {
        when (val call = calls.remove(reply.id) ?: return) {
            Call.Capabilities -> update { it.copy(driver = if (reply.ok) RoomProtocol.driver(reply.result) else false) }
            is Call.State -> if (reply.ok) {
                val parsed = RoomProtocol.parseState(reply.result)
                if (parsed.changeEvents) pushEvents = true
                update { state ->
                    val open = state.open?.takeIf { it.room.id == call.roomId } ?: return@update state
                    val updatedRoom = if (parsed.members.isNotEmpty()) open.room.copy(members = parsed.members) else open.room
                    state.copy(open = open.copy(room = updatedRoom, driverState = parsed))
                }
            }
            is Call.List -> listed(call, reply)
            is Call.Log -> logged(call, reply)
            is Call.Send -> sent(call.eventId, reply)
            is Call.Stop -> handleControlReply(call.roomId, reply, "작업을 멈추지 못했어요")
            is Call.Continue -> {
                if (reply.ok) {
                    update { state ->
                        val open = state.open?.takeIf { it.room.id == call.roomId } ?: return@update state
                        state.copy(open = open.copy(pausedDiscussionEventId = null))
                    }
                }
                handleControlReply(call.roomId, reply, "대화를 이어가지 못했어요")
            }
            is Call.RetryTask -> handleControlReply(call.roomId, reply, "다시 시도하지 못했어요")
            is Call.ApproveTask -> handleControlReply(call.roomId, reply, "승인 응답을 보내지 못했어요")
        }
    }

    private fun handleControlReply(roomId: String, reply: AssistantFrame.Reply, fallbackError: String) {
        if (!reply.ok) {
            update { it.copy(notice = reply.errorMessage?.let { m -> "$fallbackError: $m" } ?: fallbackError) }
        } else {
            readState(roomId)
            readLog()
        }
    }

    private fun readState(roomId: String) {
        if (_state.value.link != AssistantLink.Ready) return
        if (calls.values.any { it is Call.State && it.roomId == roomId }) return
        sendCall(Call.State(roomId)) { RoomProtocol.state(it, roomId) }
    }

    private fun readList() {
        if (_state.value.link != AssistantLink.Ready || calls.values.any { it is Call.List }) return
        listed.clear()
        sendCall(Call.List(0)) { RoomProtocol.list(it, 0) }
    }

    private fun listed(call: Call.List, reply: AssistantFrame.Reply) {
        // A failed read keeps the last good list, as Desktop does.
        val (rooms, next) = reply.takeIf { it.ok }?.let { RoomProtocol.rooms(it.result) } ?: return listed.clear()
        listed += rooms
        if (next != null && next > call.offset && listed.size < MAX_ROOMS) {
            if (!sendCall(Call.List(next)) { RoomProtocol.list(it, next) }) listed.clear()
            return
        }
        val all = listed.distinctBy { it.id }
        listed.clear()
        update { state ->
            // The open room keeps its name and members current; a room gone from the list stays open until left.
            val open = state.open?.let { view -> all.firstOrNull { it.id == view.room.id }?.let { view.copy(room = it) } ?: view }
            state.copy(rooms = all, open = open)
        }
    }

    private fun readLog() {
        val view = _state.value.open ?: return
        if (_state.value.link != AssistantLink.Ready || calls.values.any { it is Call.Log }) return
        sendCall(Call.Log(view.room.id, view.cursor)) { RoomProtocol.log(it, view.room.id, view.cursor) }
    }

    private fun logged(call: Call.Log, reply: AssistantFrame.Reply) {
        val view = _state.value.open?.takeIf { it.room.id == call.roomId && it.cursor == call.since } ?: return
        if (!reply.ok) {
            if (view.loading) update { it.copy(open = view.copy(loading = false), notice = "그룹 대화를 읽지 못했어요") }
            return
        }
        val page = RoomProtocol.logPage(reply.result, view.room.members) ?: return
        // A new authority epoch rewrites the log: it is read again from the start.
        if (view.epoch != null && page.epoch != null && page.epoch != view.epoch) {
            update { it.copy(open = RoomView(view.room, epoch = page.epoch)) }
            readLog()
            return
        }
        val fresh = RoomProtocol.after(view.cursor, page.events)
        if (fresh == null) {
            // A hole: read from the start immediately rather than waiting for the next poll.
            update { it.copy(open = RoomView(view.room)) }
            readLog()
            return
        }
        val messages = fresh.mapNotNull { it.message }
        val cursor = fresh.lastOrNull()?.seq ?: view.cursor
        val nextPaused = if (fresh.isNotEmpty()) page.pausedDiscussionEventId else view.pausedDiscussionEventId
        update { state ->
            val shownIds = messages.map { it.eventId }.toSet()
            state.copy(
                open = view.copy(
                    messages = (view.messages + messages).takeLast(MAX_MESSAGES),
                    cursor = cursor,
                    epoch = page.epoch ?: view.epoch,
                    loading = false,
                    pausedDiscussionEventId = nextPaused,
                ),
                // A message of this phone that the log now shows is no longer waiting.
                outgoing = state.outgoing.filterNot { it.eventId in shownIds },
            )
        }
        if (page.hasMore && fresh.isNotEmpty()) readLog()
    }

    private fun sent(eventId: String, reply: AssistantFrame.Reply) {
        cancelSendTimeout(eventId)
        val outgoing = _state.value.outgoing.firstOrNull { it.eventId == eventId } ?: return
        when (RoomProtocol.sendOutcome(reply, eventId)) {
            RoomProtocol.SendOutcome.DELIVERED -> {
                update { it.copy(outgoing = it.outgoing - outgoing) }
                readLog()
            }
            RoomProtocol.SendOutcome.REFUSED -> {
                // Proven not posted: the words come back for editing.
                update { it.copy(outgoing = it.outgoing - outgoing, notice = reply.errorMessage?.let { m -> "보내지 못했어요: $m" } ?: "보내지 못했어요") }
                if (draft.value.isBlank()) draft.value = outgoing.text
            }
            RoomProtocol.SendOutcome.UNCONFIRMED -> setSending(eventId, false)
        }
        if (!shown && _state.value.outgoing.none { it.sending }) disconnect()
    }

    private fun sendCall(call: Call, frame: (Int) -> String): Boolean =
        dispatchCall(calls, call, { nextId++ }) { id -> socket.send(gen, frame(id)) }

    private fun call(call: Call): Int {
        val id = nextId++
        calls[id] = call
        return id
    }

    private inline fun update(change: (RoomState) -> RoomState) {
        _state.value = change(_state.value)
    }

    companion object {
        @Volatile private var shared: RoomController? = null

        fun obtain(context: Context): RoomController = shared ?: synchronized(this) {
            shared ?: RoomController(context.applicationContext).also { shared = it }
        }

        internal const val LIST_POLL_MS = 10_000L
        internal const val LOG_POLL_MS = 2_000L
        internal const val BACKSTOP_POLL_MS = 15_000L
        internal const val SEND_TIMEOUT_MS = 45_000L
        private const val MAX_ROOMS = 500
        private const val MAX_MESSAGES = 1_000

        /** True when a `groups.changed` notification applies to the currently open room. */
        internal fun shouldRefreshOpenRoom(openRoomId: String?, changedRoomIds: Set<String>?): Boolean =
            openRoomId != null && (changedRoomIds == null || openRoomId in changedRoomIds)

        /** When the backend pushes `groups.changed`, polling backs off to a 15 s backstop like Desktop. */
        internal fun pollIntervalMs(pushEvents: Boolean, isLog: Boolean): Long =
            if (pushEvents) BACKSTOP_POLL_MS else if (isLog) LOG_POLL_MS else LIST_POLL_MS

        /** Registers [call] under an allocated id and rolls it back immediately if [send] returns false. */
        internal fun <T> dispatchCall(
            pending: MutableMap<Int, T>,
            call: T,
            allocateId: () -> Int,
            send: (Int) -> Boolean,
        ): Boolean {
            val id = allocateId()
            pending[id] = call
            if (!send(id)) {
                pending.remove(id)
                return false
            }
            return true
        }
    }
}
