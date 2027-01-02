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
data class RoomOutgoing(
    val eventId: String,
    val roomId: String,
    /** As the user wrote it, with names after each `@`. */
    val text: String,
    val sending: Boolean,
    /** As the server gets it, with handles instead. */
    val wire: String = text,
    /** The profile that owns the room, see [RoomRow.profile]. */
    val profile: String? = null,
    /** What goes along, as the server names it, and what people call it. */
    val files: List<String> = emptyList(),
    val fileNames: List<String> = emptyList(),
)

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
    /** The server's time of the newest event read. */
    val lastAt: Double? = null,
    /** Whether the profile that owns this room runs a driver; null until known, or for a room of the server's own. */
    val driver: Boolean? = null,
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
    /** The bots a new group can have, by profile; null when the server does not say. */
    val seatable: Set<String>? = null,
    val notice: String? = null,
) {
    /** The open room's messages still on their way, oldest first. */
    val pending: List<RoomOutgoing> get() = open?.let { view -> outgoing.filter { it.roomId == view.room.id } }.orEmpty()

    /** Nobody would answer in the open room: the profile it belongs to runs no driver. */
    val noDriver: Boolean get() = (if (open?.room?.profile != null) open.driver else driver) == false
}

/**
 * The bot group chats (gateway rooms) on their own gateway socket, apart from the chat socket so a room
 * never disturbs a running answer. The list is read every 10 s while the chats screen is shown, the open
 * room's log every 2 s, as Desktop does. Main thread only.
 */
class RoomController private constructor(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val repository = SettingsRepository(context)
    private val socket = AssistantSocket(handler, { repository.getSettings("", "").serverUrl }, ::onLink)
    private val _state = MutableStateFlow(RoomState())
    val state: StateFlow<RoomState> = _state
    /** The open room's unsent text. */
    val draft = MutableStateFlow("")
    /** The files that go with it. */
    internal val uploads = RoomUploads { method, params, done -> ask(method, params, UPLOAD_TIMEOUT_MS, done) }

    private val reader = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var gen = 0
    private var attempt = 0
    private var shown = false
    private var shownRoom: String? = null
    private var nextId = 1
    private val calls = mutableMapOf<Int, Call>()
    private val sendTimeouts = mutableMapOf<String, Runnable>()
    /** Whether the server confirmed `groups.changed` broadcasts via `groups.state.change_events`. */
    private var pushEvents = false
    /** Whether this server keeps its chats with one owner, see [AssistantProtocol.asTaken]. */
    private var authority = true
    /** Rooms of a list read that is not finished: it has more pages, or more profiles to ask. */
    private val listed = mutableListOf<RoomRow>()
    /** Profiles this read could not ask; their rooms stay as they were. */
    private val unread = mutableSetOf<String>()
    /** Profiles still to ask when the server cannot list every profile's rooms in one call. */
    private val toAsk = ArrayDeque<String>()
    /** Whether the server lists every profile's rooms at once; null until it answered. */
    private var hostWide: Boolean? = null
    /** The bots of the server besides its own, for a server that has to be asked about each. */
    private var profiles: List<String> = emptyList()
    /** What was being written in each room when it was left. */
    private val drafts = mutableMapOf<String, String>()

    private class Ask(val frame: (Int) -> String, val done: (AssistantFrame.Reply?) -> Unit) {
        var over = false
    }

    /** Asked before the socket was up: they go out once it is. */
    private val waiting = mutableListOf<Ask>()

    private sealed interface Call {
        data class Capabilities(val profile: String?) : Call
        data class State(val roomId: String) : Call
        /** [all] is every profile's rooms; otherwise those of [profile], null being the server's own. */
        data class List(val offset: Int, val all: Boolean, val profile: String? = null) : Call
        data class Log(val roomId: String, val since: Long) : Call
        data class Send(val eventId: String) : Call
        data class Stop(val roomId: String) : Call
        data class Create(val roomId: String) : Call
        data class Rename(val roomId: String) : Call
        data class Continue(val roomId: String) : Call
        data class RetryTask(val roomId: String, val taskId: String) : Call
        data class ApproveTask(val roomId: String, val requestId: String) : Call
        /** A call somebody else made here, see [ask]. */
        class Asked(val ask: Ask) : Call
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
        syncShown()
        if (on) { noticeServer(); connect() } else {
            handler.removeCallbacks(listPoll)
            handler.removeCallbacks(logPoll)
            // A message still on its way is not dropped: the socket stays until its reply came.
            if (_state.value.outgoing.none { it.sending }) disconnect()
        }
    }

    /** The other bots of the server, by profile name: a group can belong to any of them. */
    fun setProfiles(names: List<String>) {
        if (names == profiles) return
        profiles = names
        if (hostWide == false) readList()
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
            keepDraft()
            draft.value = drafts.remove(roomId).orEmpty()
            update { it.copy(open = RoomView(room)) }
        }
        uploads.of(room)
        readDriver()
        handler.removeCallbacks(logPoll)
        handler.post(logPoll)
        readState(roomId)
        return true
    }

    fun close() {
        handler.removeCallbacks(logPoll)
        keepDraft()
        draft.value = ""
        uploads.of(null)
        update { it.copy(open = null) }
    }

    private fun keepDraft() {
        val left = _state.value.open?.room?.id ?: return
        if (draft.value.isBlank()) drafts.remove(left) else drafts[left] = draft.value
    }

    fun noticeShown() = update { it.copy(notice = null) }

    /** Takes what was picked on the phone along with the message that is being written. */
    fun attach(uris: List<android.net.Uri>) {
        val room = _state.value.open?.room?.id ?: return
        uris.take(RoomUploads.MOST).forEach { uri ->
            reader.execute {
                val read = runCatching {
                    val picture = if (SharedToBot.isPhoto(context, uri)) runCatching { AssistantImages.prepare(context, uri) }.getOrNull() else null
                    val file = picture ?: AssistantImages.file(context, uri)
                    RoomFileBytes(file.filename, file.mime ?: "image/jpeg", file.base64, file.base64.length * 3L / 4, picture?.thumbnail)
                }.getOrNull()
                handler.post {
                    // The user went to another group meanwhile.
                    if (_state.value.open?.room?.id != room) return@post
                    val why = if (read == null) "파일을 읽지 못했어요. 8MB보다 크면 보낼 수 없어요" else uploads.add(UUID.randomUUID().toString(), read)
                    if (why != null) update { it.copy(notice = why) }
                }
            }
        }
    }

    /** Makes a group of [bots]; it is opened through [onMade] once the server has it. */
    fun create(name: String, bots: List<ProfileRow>, made: (String) -> Unit) {
        val roomId = UUID.randomUUID().toString()
        val asked = _state.value.link == AssistantLink.Ready && sendCall(Call.Create(roomId)) { RoomProtocol.create(it, roomId, name, bots) }
        if (asked) onMade = made else update { it.copy(notice = "서버에 연결되어 있지 않아 그룹을 만들 수 없어요") }
    }

    private var onMade: ((String) -> Unit)? = null

    fun rename(roomId: String, name: String) {
        val asked = _state.value.link == AssistantLink.Ready &&
            sendCall(Call.Rename(roomId)) { RoomProtocol.rename(it, roomId, UUID.randomUUID().toString(), name, profileOf(roomId)) }
        if (!asked) update { it.copy(notice = "서버에 연결되어 있지 않아 이름을 바꿀 수 없어요") }
    }

    /**
     * One call that has nothing to do with rooms, on this socket. [done] runs once: with the answer, or with
     * null when none came, which does not say whether the server did what was asked.
     */
    fun ask(method: String, params: org.json.JSONObject, done: (AssistantFrame.Reply?) -> Unit) = ask(method, params, SEND_TIMEOUT_MS, done)

    private fun ask(method: String, params: org.json.JSONObject, patience: Long, done: (AssistantFrame.Reply?) -> Unit) {
        // Written when it goes out: only then is it known which kind of server is there.
        val ask = Ask({ id -> AssistantProtocol.request(id, method, AssistantProtocol.asTaken(method, params, authority)) }, done)
        handler.postDelayed({ answer(ask, null) }, patience)
        when (_state.value.link) {
            AssistantLink.Ready -> put(ask)
            // Nothing would ever come over this link again by itself. Somebody wants something now, so it is tried
            // once more; refused again, whoever waits is told.
            AssistantLink.SignedOut, AssistantLink.Unsupported, AssistantLink.Idle -> if (shown) {
                waiting += ask
                connect()
            } else handler.post { answer(ask, null) }
            else -> waiting += ask
        }
    }

    private fun put(ask: Ask) {
        if (!ask.over && !sendCall(Call.Asked(ask), ask.frame)) answer(ask, null)
    }

    private fun answer(ask: Ask, reply: AssistantFrame.Reply?) {
        if (ask.over) return
        ask.over = true
        waiting -= ask
        ask.done(reply)
    }

    private fun created(roomId: String, reply: AssistantFrame.Reply) {
        val room = reply.result?.takeIf { reply.ok }?.let { RoomProtocol.room(it.optJSONObject("room")) }
        val made = onMade
        onMade = null
        if (room == null) {
            update { it.copy(notice = reply.errorMessage?.let { m -> "그룹을 만들지 못했어요: $m" } ?: "그룹을 만들지 못했어요") }
            return
        }
        update { it.copy(rooms = mergeRooms(listOf(room) + it.rooms, emptyList(), emptySet())) }
        made?.invoke(roomId)
        readList()
    }

    /** A group whose creation was not answered before the socket went: it may exist, and the list will tell. */
    private fun dropCalls() {
        if (calls.values.any { it is Call.Create }) update { it.copy(notice = "연결이 끊겨 그룹이 만들어졌는지 확인하지 못했어요. 목록을 확인해 주세요") }
        onMade = null
        val asked = calls.values.filterIsInstance<Call.Asked>()
        calls.clear()
        asked.forEach { answer(it.ask, null) }
    }

    /** Cancels queued or running work in the open room (`groups.stop`). */
    fun stopRoom() {
        val roomId = _state.value.open?.room?.id ?: return
        if (_state.value.link != AssistantLink.Ready) {
            update { it.copy(notice = "서버에 연결되어 있지 않아 멈출 수 없어요") }
            return
        }
        val cancelId = UUID.randomUUID().toString()
        if (!sendCall(Call.Stop(roomId)) { RoomProtocol.stop(it, roomId, cancelId, owner()) }) {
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
        if (!sendCall(Call.Continue(view.room.id)) { RoomProtocol.continueDiscussion(it, view.room.id, discussionId, view.room.profile) }) {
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
                RoomProtocol.retryTask(it, roomId, action.taskId, action.memberId, action.executionGeneration, owner())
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
            RoomProtocol.allowance(action.choices) ?: return update { it.copy(notice = "이 승인은 데스크톱 앱에서 답해 주세요") }
        } else {
            action.choices.firstOrNull { it == "deny" } ?: "deny"
        }
        if (!sendCall(Call.ApproveTask(roomId, action.requestId)) {
                RoomProtocol.approveTask(it, roomId, action.memberId, action.taskId, action.executionGeneration, choice, action.requestId, owner())
            }
        ) {
            update { it.copy(notice = "승인 응답을 보내지 못했어요") }
        }
    }

    private fun owner(): String? = _state.value.open?.room?.profile

    /**
     * Sends the draft to the open room. One message at a time, as Desktop keeps one per room. [encode] turns
     * the names after an `@` into what the server reads there.
     */
    fun send(encode: (String) -> String = { it }) {
        val view = _state.value.open ?: return
        val text = draft.value.trim()
        if ((text.isEmpty() && uploads.files.value.isEmpty()) || !uploads.settled || _state.value.pending.isNotEmpty() || _state.value.noDriver) return
        val outgoing = RoomOutgoing(UUID.randomUUID().toString(), view.room.id, text, sending = false, wire = encode(text), profile = view.room.profile,
            fileNames = uploads.files.value.map { it.name }, files = uploads.take())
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
        giveBack(outgoing)
    }

    /** The words of a message that was not posted go back to the field of its own room, before what was written there since. */
    private fun giveBack(outgoing: RoomOutgoing) {
        if (_state.value.open?.room?.id == outgoing.roomId) draft.value = returned(outgoing.text, draft.value)
        else drafts[outgoing.roomId] = returned(outgoing.text, drafts[outgoing.roomId].orEmpty())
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
        if (!socket.send(gen, RoomProtocol.send(id, outgoing.roomId, outgoing.eventId, outgoing.wire, outgoing.profile, outgoing.files))) {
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

    /** The server the rooms here are from. */
    private var server: String? = null

    /** Another server was chosen: its rooms are others, and what was still being sent here was meant for the one before. */
    fun noticeServer() {
        val now = ServerMark.of(repository.getSettings("", "").serverUrl) ?: return
        val before = server
        server = now
        if (before == null || before == now) return
        handler.removeCallbacks(listPoll)
        handler.removeCallbacks(logPoll)
        disconnect()
        hostWide = null
        profiles = emptyList()
        drafts.clear()
        draft.value = ""
        read.clear()
        _state.value = RoomState()
        syncShown()
        if (shown) connect()
    }

    /** What was asked on a socket that is gone gets no answer: a read is free to be asked again, a message waits for Retry. */
    private fun forgetCalls() {
        dropCalls()
        dropRead()
        cancelAllSendTimeouts()
        pushEvents = false
        if (_state.value.outgoing.any { it.sending }) update { state -> state.copy(outgoing = state.outgoing.map { it.copy(sending = false) }) }
    }

    private fun connect() {
        socket.close(gen)
        gen++
        forgetCalls()
        update { it.copy(link = AssistantLink.Minting(attempt)) }
        socket.mint(gen)
    }

    private fun disconnect() {
        socket.close(gen)
        gen++
        forgetCalls()
        attempt = 0
        update { it.copy(link = AssistantLink.Idle) }
    }

    private fun onLink(input: AssistantInput) {
        if (input !is AssistantInput.LinkInput || input.gen != gen) return
        when (input) {
            is AssistantInput.Ticket -> when {
                input.result.signedOut -> refused(AssistantLink.SignedOut)
                input.result.unsupported -> refused(AssistantLink.Unsupported)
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

    /** There will be no socket until the user does something: whoever waits for one is told now. */
    private fun refused(link: AssistantLink) {
        android.util.Log.w("HermesAssistant", "groups: the server refused the connection ($link), try $attempt")
        update { it.copy(link = link) }
        waiting.toList().forEach { answer(it, null) }
    }

    private fun backoff() {
        // A message whose reply was lost with the socket is unconfirmed, never resent on its own.
        forgetCalls()
        update { it.copy(link = if (shown) AssistantLink.Backoff(attempt) else AssistantLink.Idle) }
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
                authority = frame.authority
                // The server may be another version than before the socket dropped.
                hostWide = null
                update { it.copy(link = AssistantLink.Ready) }
                sendCall(Call.Capabilities(null)) { RoomProtocol.capabilities(it) }
                waiting.toList().also { waiting.clear() }.forEach(::put)
                readDriver()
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
            is Call.Asked -> answer(call.ask, reply)
            is Call.Capabilities -> {
                val runs = reply.ok && RoomProtocol.driver(reply.result)
                update { state ->
                    if (call.profile == null) state.copy(driver = runs, seatable = RoomProtocol.seatable(reply.result))
                    else state.copy(open = state.open?.let { if (it.room.profile == call.profile) it.copy(driver = runs) else it })
                }
            }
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
            is Call.Create -> created(call.roomId, reply)
            is Call.Rename -> if (reply.ok) readList()
                else update { it.copy(notice = reply.errorMessage?.let { m -> "이름을 바꾸지 못했어요: $m" } ?: "이름을 바꾸지 못했어요") }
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
        sendCall(Call.State(roomId)) { RoomProtocol.state(it, roomId, profileOf(roomId)) }
    }

    /** The profile that owns [roomId], as the open room or the list names it. */
    private fun profileOf(roomId: String): String? =
        (_state.value.open?.room?.takeIf { it.id == roomId } ?: _state.value.rooms.firstOrNull { it.id == roomId })?.profile

    /** A room of another profile is answered by that profile's driver, so it is asked about its own. */
    private fun readDriver() {
        val view = _state.value.open ?: return
        val profile = view.room.profile ?: return
        if (_state.value.link != AssistantLink.Ready || view.driver != null) return
        sendCall(Call.Capabilities(profile)) { RoomProtocol.capabilities(it, profile) }
    }

    /**
     * Reads the rooms of every bot of the server. A room belongs to one profile, and `groups.list` only has
     * those of the profile asked; a server without the call for all of them is asked about one after another.
     */
    private fun readList() {
        if (_state.value.link != AssistantLink.Ready || calls.values.any { it is Call.List }) return
        dropRead()
        if (hostWide == false) toAsk += profiles
        askList(Call.List(0, all = hostWide != false))
    }

    private fun askList(call: Call.List): Boolean {
        val sent = sendCall(call) { if (call.all) RoomProtocol.listAll(it, call.offset) else RoomProtocol.list(it, call.offset, call.profile) }
        if (!sent) dropRead()
        return sent
    }

    private fun dropRead() {
        listed.clear()
        unread.clear()
        toAsk.clear()
    }

    private fun listed(call: Call.List, reply: AssistantFrame.Reply) {
        val page = reply.takeIf { it.ok }?.let { RoomProtocol.rooms(it.result) }
        if (page == null) {
            when {
                // Not a call this server has, or not for this sign-in: from now on each profile is asked.
                call.all && hostWide == null -> {
                    hostWide = false
                    readList()
                }
                // One bot that cannot be read hides only its own rooms, and only the new ones.
                call.profile != null -> {
                    unread += call.profile
                    nextList()
                }
                // A failed read keeps the last good list, as Desktop does.
                else -> dropRead()
            }
            return
        }
        val (rooms, next) = page
        if (call.all) {
            hostWide = true
            unread += RoomProtocol.unreadProfiles(reply.result)
        }
        listed += if (call.profile == null) rooms else rooms.map { it.copy(profile = call.profile) }
        if (next != null && next > call.offset && listed.size < MAX_ROOMS) askList(call.copy(offset = next)) else nextList()
    }

    /** Asks the next profile, or shows what was read. */
    private fun nextList() {
        toAsk.removeFirstOrNull()?.let { profile ->
            askList(Call.List(0, all = false, profile = profile))
            return
        }
        val all = mergeRooms(listed.toList(), _state.value.rooms, unread.toSet())
        dropRead()
        update { state ->
            // The open room keeps its name and members current; a room gone from the list stays open until left.
            val open = state.open?.let { view -> all.firstOrNull { it.id == view.room.id }?.let { view.copy(room = it) } ?: view }
            state.copy(rooms = all, open = open)
        }
    }

    private fun readLog() {
        val view = _state.value.open ?: return
        if (_state.value.link != AssistantLink.Ready || calls.values.any { it is Call.Log }) return
        sendCall(Call.Log(view.room.id, view.cursor)) { RoomProtocol.log(it, view.room.id, view.cursor, view.room.profile) }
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
            update { it.copy(open = RoomView(view.room, epoch = page.epoch, driver = view.driver)) }
            readLog()
            return
        }
        val fresh = RoomProtocol.after(view.cursor, page.events)
        if (fresh == null) {
            // A hole: read from the start immediately rather than waiting for the next poll.
            update { it.copy(open = RoomView(view.room, driver = view.driver)) }
            readLog()
            return
        }
        val messages = fresh.mapNotNull { it.message }
        val cursor = fresh.lastOrNull()?.seq ?: view.cursor
        if (shown) read[view.room.id] = maxOf(cursor, read[view.room.id] ?: 0L)
        messages.lastOrNull { !it.mine }?.memberId?.let { ListPrefs.noteSpeaker(context, view.room.id, it) }
        val nextPaused = if (fresh.isNotEmpty()) page.pausedDiscussionEventId else view.pausedDiscussionEventId
        update { state ->
            val shownIds = messages.map { it.eventId }.toSet()
            state.copy(
                open = view.copy(
                    messages = (view.messages + messages).takeLast(MAX_MESSAGES),
                    cursor = cursor,
                    epoch = page.epoch ?: view.epoch,
                    loading = false,
                    lastAt = fresh.mapNotNull { it.at }.maxOrNull() ?: view.lastAt,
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
                giveBack(outgoing)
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
        syncShown()
    }

    /** The group on screen is not told about in the tray. */
    private fun syncShown() {
        val id = _state.value.open?.room?.id.takeIf { shown }
        if (id == shownRoom) return
        shownRoom = id
        AssistantController.shownOnScreen(context, "rooms", setOfNotNull(id))
    }

    companion object {
        /** How far each group was read on screen, by its id: what came after is news. Main thread only. */
        internal val read = mutableMapOf<String, Long>()
        @Volatile private var shared: RoomController? = null

        fun obtain(context: Context): RoomController = shared ?: synchronized(this) {
            shared ?: RoomController(context.applicationContext).also { shared = it }
        }

        internal const val LIST_POLL_MS = 10_000L
        internal const val LOG_POLL_MS = 2_000L
        internal const val BACKSTOP_POLL_MS = 15_000L
        internal const val SEND_TIMEOUT_MS = 45_000L

        /** A file of the largest size over a slow mobile connection. */
        internal const val UPLOAD_TIMEOUT_MS = 180_000L
        private const val MAX_ROOMS = 500
        private const val MAX_MESSAGES = 1_000

        /** The chosen server may have changed. */
        fun noticeServers() { shared?.noticeServer() }

        /** What a room's field holds once [back] was given back to it. */
        internal fun returned(back: String, written: String): String = if (written.isBlank()) back else back + "\n" + written

        /** The rooms just [read], newest first and each once, with the [known] ones of the [unread] profiles. */
        internal fun mergeRooms(read: List<RoomRow>, known: List<RoomRow>, unread: Set<String>): List<RoomRow> =
            (read + known.filter { it.profile in unread }).sortedByDescending { it.updatedAt ?: 0.0 }.distinctBy { it.id }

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
