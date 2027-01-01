package com.hermeswebui.android.webapp

import android.os.Handler
import android.os.PowerManager
import android.os.SystemClock
import android.webkit.CookieManager
import android.content.Context
import java.net.URI
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import com.hermeswebui.android.core.security.sha256Hex
import org.json.JSONObject

/** The configured server's gateway endpoints, under its base path. */
data class MonitorEndpoint(val origin: String, val ticketUrl: String, val socketUrl: String) {
    /** A server API address under the same base path as the ticket endpoint, e.g. `/api/ui-preferences`. */
    fun api(path: String): String = ticketUrl.substringBefore("/api/webapp/") + path

    companion object {
        fun from(serverUrl: String): MonitorEndpoint? {
            val uri = runCatching { URI(serverUrl.trim()) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host ?: return null
            if (scheme != "http" && scheme != "https") return null
            val authority = if (uri.port == -1) host else "$host:${uri.port}"
            val base = uri.rawPath.orEmpty().trimEnd('/')
            val socketScheme = if (scheme == "https") "wss" else "ws"
            return MonitorEndpoint(
                origin = "$scheme://$authority",
                ticketUrl = "$scheme://$authority$base/api/webapp/socket-ticket?socket=gateway",
                socketUrl = "$socketScheme://$authority$base/api/ws?native_dial=browser",
            )
        }
    }
}

/**
 * The monitor's sockets and timers. It decides nothing: it runs the reducer's monitor effects and
 * reports each callback, tagged with its attempt, through [deliver] on [handler]'s thread.
 */
internal class GatewayMonitorLink(
    context: Context,
    private val handler: Handler,
    /** How far the groups were read on this phone's screens, and their texts as people read them. */
    roomsRead: () -> Map<String, Long> = { emptyMap() },
    roomText: (com.hermeswebui.android.assistant.RoomRow, String) -> String = { _, text -> text },
    private val roomSpoke: (GatewayEvent.GroupMessage) -> Unit = {},
    /** The server's bots, and the routines that are to end without a sound. */
    bots: () -> List<String> = { emptyList() },
    /** The server's own bot among them; its chats are what an unnamed question is about. */
    private val ownBot: () -> String? = { null },
    quietRoutine: (job: String, profile: String) -> Boolean = { _, _ -> false },
    private val deliver: (WebappInput) -> Unit,
) {
    private val sockets = SignInGate.socketClient(PING_INTERVAL_S)
    private val powerManager = runCatching { context.getSystemService(PowerManager::class.java) }.getOrNull()

    private var gen = -1
    private var endpoint: MonitorEndpoint? = null
    private var cookieUrl: String? = null
    private var cookie: String? = null
    private var mintCall: SignInGate.Handle? = null
    private var refreshCall: SignInGate.Handle? = null
    private var refreshedAt = 0L
    private var refreshAttemptAt = 0L
    private var socket: WebSocket? = null
    private val preferences = context.getSharedPreferences("hermes_monitor_cursors", Context.MODE_PRIVATE)
    private var cursorKey: String? = null
    private val saveCursors = Runnable { persistCursors() }
    private var sessionAuthority = false
    private val watermarks = linkedMapOf<String, Long>()
    private var replayCursors = emptyMap<String, Pair<Long, String>>()
    private val sessionEpochs = mutableMapOf<String, String>()
    private var replayEpoch: String? = null
    private var nextReplayId = -2
    private val replayRequests = mutableMapOf<Int, Pair<String, Boolean>>()
    /** Calls of [rooms] on their way, by request id. */
    private val asked = mutableMapOf<Int, (JSONObject?) -> Unit>()
    private fun call(method: String, params: JSONObject, reply: (JSONObject?) -> Unit) {
        val id = nextReplayId--
        val request = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params)
        if (socket?.send(request.toString()) == true) asked[id] = reply
    }
    private val rooms = RoomWatch(
        send = ::call,
        later = { delay, run -> handler.postDelayed(run, delay) },
        read = roomsRead,
        readable = roomText,
        deliver = {
            roomSpoke(it)
            deliver(WebappInput.MonitorReceived(gen, MonitorFrame.Inbound(it)))
            scheduleCursorSave()
        },
    )
    private val everyBot = bots
    private val quick = QuickTurns()

    /** Reads how the chat [id] ends now: its last rows, or the whole of it from a server that gives no less. Null when it gives neither. */
    private fun readEnd(id: String, bot: String?, reply: (QuickTurns.End?) -> Unit) {
        val chat = { JSONObject().put("session_id", id).apply { if (!bot.isNullOrEmpty()) put("profile", bot) } }
        call("session.transcript", chat().put("order", "latest").put("limit", LAST_ROWS)) { page ->
            if (page?.optJSONArray("rows") != null) reply(QuickTurns.end(page))
            else call("session.resume", chat()) { resumed ->
                if (resumed != null) attached += id
                reply(resumed?.let(QuickTurns::end))
            }
        }
    }

    private fun ended(sessionId: String, end: QuickTurns.End) =
        deliver(WebappInput.MonitorReceived(gen, MonitorFrame.Inbound(GatewayEvent.TurnEnded(sessionId, end.outcome, end.words, null))))

    /** Tells of an answer of [bot] in chat [id] that came and went between two looks. */
    private fun tellQuick(id: String, bot: String?) = readEnd(id, bot) { end ->
        if (end?.words != null) ended(id, end)
    }

    /** Tells of an answer that was awaited in chat [storedId] and ended unheard. */
    fun tellEnd(gen: Int, sessionId: String, storedId: String, bot: String?) {
        if (gen != this.gen) return
        readEnd(storedId, bot) { end ->
            ended(sessionId, end ?: QuickTurns.End(TurnOutcome.COMPLETE, null))
        }
    }

    /** The chats [ids] were on screen until now: what they say by the next look was read there. */
    fun seen(ids: Set<String>) {
        if (ids.isEmpty()) return
        ids.forEach(quick::heard)
        if (socket != null) lookSoon()
    }

    private val routines = RoutineWatch(
        send = ::call,
        later = { delay, run -> handler.postDelayed(run, delay) },
        bots = bots, quiet = quietRoutine,
        gather = { changeGapMs(runCatching { powerManager?.isInteractive != false }.getOrDefault(true)) },
        deliver = {
            deliver(WebappInput.MonitorReceived(gen, MonitorFrame.Inbound(it)))
            scheduleCursorSave()
        },
    )
    /** The server says when a chat or a group moved, so looking for running chats is only a backstop. */
    private var changeEvents = false
    private var polledAt = 0L
    private var routinesAt = 0L
    /** The stored ids of the chats this socket is attached to: their news comes by itself. */
    private val attached = mutableSetOf<String>()
    /** The same, from the moment it asked to be. What such a chat did before is told once it is, not by a look. */
    private val following = mutableMapOf<Int, String>()
    private val pollActive = object : Runnable {
        override fun run() {
            val activeSocket = socket ?: return
            polledAt = SystemClock.elapsedRealtime()
            val sent = activeSocket.send("""{"jsonrpc":"2.0","id":-1,"method":"session.active_list","params":{}}""")
            if (!sent) {
                deliver(WebappInput.MonitorClosed(gen))
                return
            }
            // Without a name the server tells of its own bot's chats alone.
            val own = ownBot()
            val others = if (own != null) everyBot().filter { it != own } else emptyList()
            others.forEach { bot ->
                call("session.active_list", JSONObject().put("profile", bot)) { result ->
                    if (result == null) return@call
                    val live = GatewayProtocol.parseActiveSessions(result, bot)
                    live.forEach { deliver(WebappInput.MonitorReceived(gen, MonitorFrame.Inbound(it))) }
                    lookQuick(bot, result)
                }
            }
            val interactive = runCatching { powerManager?.isInteractive != false }.getOrDefault(true)
            handler.removeCallbacks(this)
            handler.postDelayed(this, activePollIntervalMs(interactive, changeEvents, others.isNotEmpty()))
            // What the other bots' routines bring is announced no better than their chats.
            if (others.isNotEmpty() && polledAt - routinesAt >= ROUTINES_MS) {
                routinesAt = polledAt
                routines.changed(others.toSet())
            }
        }
    }
    /** [result] is the list of the live chats of [bot]; null is the server's own. */
    private fun lookQuick(bot: String?, result: JSONObject) =
        quick.look(bot.orEmpty(), result).filter { it !in attached && it !in following.values }.forEach { tellQuick(it, bot) }

    private val deadlines = mutableMapOf<String, Runnable>()
    private val answerDeadlines = mutableMapOf<RpcId, Runnable>()
    private val retry = Runnable { deliver(WebappInput.RetryDue(gen)) }
    private val ping = object : Runnable {
        override fun run() {
            if (socket == null) return
            // OkHttp's protocol-level ping keeps the socket alive; this timer only checks whether the
            // 6-hour sign-in refresh is due without sending duplicate app pings.
            refreshSignInIfDue()
            handler.postDelayed(this, SIGN_IN_LOOK_MS)
        }
    }

    /** Mints a one-use ticket with the page's cookie; [cookie] is read now, on the main thread. */
    fun mint(gen: Int, serverUrl: String?, cookie: String?) {
        close(this.gen)
        this.gen = gen
        val target = serverUrl?.let(MonitorEndpoint::from)
        endpoint = target
        val key = serverUrl?.let(::sha256Hex)
        if (key != cursorKey) {
            persistCursors()
            cursorKey = key
            watermarks.clear()
            sessionEpochs.clear()
            replayEpoch = null
            rooms.clear()
            routines.clear()
            loadCursors()
        }
        this.cookie = cookie
        cookieUrl = serverUrl
        if (target == null || serverUrl == null) {
            post(WebappInput.TicketMinted(gen, null))
            return
        }
        refreshedAt = SystemClock.elapsedRealtime()
        refreshAttemptAt = 0L
        mintCall = SignInGate.mint(target, serverUrl, cookie) { result ->
            handler.post {
                if (gen != this.gen) return@post
                result.cookie?.let { this.cookie = it }
                deliver(WebappInput.TicketMinted(gen, result.ticket, signedOut = result.signedOut))
            }
        }
    }

    /**
     * A socket that stays up for a day makes no request, and the sign-in's refresh token expires after
     * 24 hours unused. An unused ticket request every [SIGN_IN_REFRESH_MS] makes the gateway refresh it;
     * [keepCookies] stores the result. Timed on the real clock, which also counts time asleep.
     */
    private fun refreshSignInIfDue() {
        val target = endpoint ?: return
        val url = cookieUrl ?: return
        val now = SystemClock.elapsedRealtime()
        if (!shouldRefreshSignIn(now, refreshedAt, refreshAttemptAt)) return
        refreshAttemptAt = now
        val currentGen = gen
        refreshCall?.cancel()
        refreshCall = SignInGate.mint(target, url, cookie) { result ->
            handler.post {
                if (currentGen != this.gen) return@post
                result.cookie?.let { fresh -> cookie = fresh }
                when {
                    result.signedOut -> deliver(WebappInput.TicketMinted(currentGen, null, signedOut = true))
                    result.ticket != null -> {
                        refreshedAt = SystemClock.elapsedRealtime()
                        deliver(WebappInput.TicketMinted(currentGen, result.ticket))
                    }
                }
            }
        }
    }

    fun dial(gen: Int, ticket: String) {
        val target = endpoint ?: return post(WebappInput.MonitorClosed(gen))
        if (gen != this.gen) return
        replayCursors = watermarks.mapNotNull { (sid, seq) ->
            (sessionEpochs[sid] ?: replayEpoch)?.let { sid to (seq to it) }
        }.toMap()
        val request = Request.Builder()
            .url(target.socketUrl)
            .header("Origin", target.origin)
            .header("Sec-WebSocket-Protocol", "$PROTOCOL, $TICKET_PROTOCOL_PREFIX$ticket")
            .apply { cookie?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) } }
            .build()
        socket = sockets.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                keepCookies(gen, response)
                handler.post {
                    if (gen != this@GatewayMonitorLink.gen) return@post
                    handler.removeCallbacks(ping)
                    handler.postDelayed(ping, SIGN_IN_LOOK_MS)
                    armDeadline("ready", gen)
                    deliver(WebappInput.MonitorOpened(gen))
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                // Read once, here: an answer being written elsewhere sends many of these.
                val response = runCatching { JSONObject(text) }.getOrNull() ?: return
                if (response.opt("id") == -1 && response.optJSONObject("result") != null) {
                    val result = response.optJSONObject("result") ?: return
                    handler.post {
                        if (gen != this@GatewayMonitorLink.gen) return@post
                        // The bot's name is for the alert; an older server is not asked for its own bot by name.
                        val events = GatewayProtocol.parseActiveSessions(result, if (sessionAuthority) ownBot() else null)
                        events.forEach { deliver(WebappInput.MonitorReceived(gen, MonitorFrame.Inbound(it))) }
                        // An older server counts from when a chat was opened, which tells nothing of an answer.
                        if (sessionAuthority) lookQuick(null, result)
                    }
                    return
                }
                val replayId = response.opt("id") as? Int
                if (replayId != null && replayId < -1) {
                    handler.post {
                        if (gen != this@GatewayMonitorLink.gen) return@post
                        asked.remove(replayId)?.let { reply -> return@post reply(response.optJSONObject("result")) }
                        val (expected, baseline) = replayRequests.remove(replayId) ?: return@post
                        response.optJSONObject("result")?.let { replayed(expected, baseline, it) }
                        deliver(WebappInput.MonitorReceived(gen, MonitorFrame.CaughtUp(expected)))
                    }
                    return
                }
                val frame = GatewayProtocol.parseMonitorFrame(response)
                if (frame == null) {
                    val params = response.optJSONObject("params")
                    if (response.optString("method") == "event" && params != null) {
                        handler.post {
                            if (gen != this@GatewayMonitorLink.gen) return@post
                            when (params.optString("type")) {
                                "sessions.changed" -> {
                                    chatsChanged(changedChats(params.optJSONObject("payload")))
                                    routines.changed(changedBots(params.optJSONObject("payload")))
                                }
                                "groups.changed" -> rooms.changed(changedRooms(params.optJSONObject("payload")))
                                else -> recordWatermark(params)
                            }
                        }
                    }
                    return
                }
                handler.post {
                    if (gen != this@GatewayMonitorLink.gen) return@post
                    val params = response.optJSONObject("params")
                    if (frame == MonitorFrame.Ready) {
                        changeEvents = params?.optJSONObject("payload")?.optBoolean("change_events") == true
                        sessionAuthority = params?.optJSONObject("payload")?.optBoolean("session_authority") == true
                        val epoch = params?.optJSONObject("payload")?.optString("replay_epoch")?.takeIf { it.isNotBlank() }
                        if (epoch != null && replayEpoch != epoch) {
                            val oldEpoch = replayEpoch
                            val stale = sessionEpochs.filterValues { it == oldEpoch }.keys.toList()
                            stale.forEach { watermarks.remove(it); sessionEpochs.remove(it) }
                            replayCursors = replayCursors.filterValues { it.second != oldEpoch }
                            replayEpoch = epoch
                            scheduleCursorSave()
                        }
                    } else if (params != null && response.optString("method") == "event") recordWatermark(params)
                    when (frame) {
                        MonitorFrame.Ready -> {
                            clearDeadline("ready")
                            handler.removeCallbacks(pollActive)
                            handler.post(pollActive)
                            rooms.connected()
                            routines.connected()
                        }
                        is MonitorFrame.Resumed -> {
                            clearDeadline("resume:${frame.requestId}")
                            val followed = following.remove(frame.requestId)
                            frame.snapshot?.let { attached += setOfNotNull(followed, it.storedId) }
                        }
                        is MonitorFrame.AnswerAck -> answerDeadlines.remove(frame.rpcId)?.let(handler::removeCallbacks)
                        else -> Unit
                    }
                    deliver(WebappInput.MonitorReceived(gen, frame))
                    if (frame is MonitorFrame.Resumed && frame.snapshot != null && !requestReplay(frame.snapshot.runtimeId)) {
                        deliver(WebappInput.MonitorReceived(gen, MonitorFrame.CaughtUp(frame.snapshot.runtimeId)))
                    }
                    if (frame is MonitorFrame.Inbound && frame.event is GatewayEvent.TurnEnded) {
                        // Told now: the next look must not take its words for news, also over another connection.
                        quick.heard(frame.event.sessionId)
                        lookSoon()
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(NORMAL_CLOSURE, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = post(WebappInput.MonitorClosed(gen))

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = post(WebappInput.MonitorClosed(gen))
        })
    }

    /**
     * Chats moved on the server: one among them may have begun an answer. [ids] are their stored ids, null when
     * the server does not say. A chat this socket follows tells its own news. While an answer is written this
     * comes every few seconds, so the look waits its turn.
     */
    private fun chatsChanged(ids: Set<String>?) {
        if (ids == null || !attached.containsAll(ids)) lookSoon()
    }

    private fun lookSoon() {
        val interactive = runCatching { powerManager?.isInteractive != false }.getOrDefault(true)
        val wait = (polledAt + changeGapMs(interactive) - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        handler.removeCallbacks(pollActive)
        handler.postDelayed(pollActive, wait)
    }

    fun sendAnswer(gen: Int, id: RpcId, frame: String): Boolean {
        if (gen != this.gen) return false
        val body = runCatching { JSONObject(frame).apply { if (!has("method")) put("hermes_android_ack", true) }.toString() }.getOrNull() ?: return false
        if (socket?.send(body) != true) return false
        answerDeadlines.remove(id)?.let(handler::removeCallbacks)
        val deadline = Runnable {
            answerDeadlines.remove(id)
            deliver(WebappInput.SendResult(id, false, uncertain = true))
        }
        answerDeadlines[id] = deadline
        handler.postDelayed(deadline, RESPONSE_TIMEOUT_MS)
        return true
    }

    /** What the chat [expected] did since its last event that was heard here. [baseline]: none was, this only learns where it stands. */
    private fun replayed(expected: String, baseline: Boolean, result: JSONObject) {
        val epoch = result.optString("replay_epoch").takeIf { it.isNotBlank() }
            ?: result.optString("epoch").takeIf { it.isNotBlank() } ?: return
        val events = result.optJSONArray("events") ?: return
        if (baseline || result.optBoolean("snapshot_required") || result.optBoolean("truncated")) {
            val latest = (result.opt("latest_seq") as? Number)?.toLong() ?: 0L
            if (sessionEpochs[expected] != epoch) watermarks.remove(expected)
            sessionEpochs[expected] = epoch
            if (expected !in watermarks || latest > (watermarks[expected] ?: 0L)) watermarks[expected] = latest
            scheduleCursorSave()
            return
        }
        if (replayCursors[expected]?.second != epoch) return
        for (i in 0 until events.length()) {
            val params = events.optJSONObject(i) ?: continue
            if (params.optString("session_id") != expected) continue
            GatewayProtocol.parseInbound(JSONObject().put("method", "event").put("params", params))?.let {
                deliver(WebappInput.MonitorReceived(gen, MonitorFrame.Inbound(it)))
                if (it is GatewayEvent.TurnEnded) quick.heard(expected)
            }
            recordWatermark(params)
        }
    }

    private fun recordWatermark(params: JSONObject) {
        val sid = params.optString("session_id").takeIf { it.isNotBlank() } ?: return
        val seq = (params.opt("seq") as? Number)?.toLong() ?: return
        val epoch = params.optString("replay_epoch").takeIf { it.isNotBlank() } ?: replayEpoch ?: return
        if (sessionEpochs[sid] != epoch) {
            sessionEpochs[sid] = epoch
            watermarks.remove(sid)
        }
        if (seq <= (watermarks[sid] ?: 0L)) return
        watermarks.remove(sid)
        watermarks[sid] = seq
        while (watermarks.size > 256) {
            val oldest = watermarks.keys.first()
            watermarks.remove(oldest)
            sessionEpochs.remove(oldest)
        }
        scheduleCursorSave()
    }

    /** A visible app has shown recent events itself; do not replay those on the next background run. */
    fun clearReplayCursors(serverUrl: String?) {
        handler.removeCallbacks(saveCursors)
        watermarks.clear()
        sessionEpochs.clear()
        replayCursors = emptyMap()
        replayRequests.clear()
        rooms.clear()
        routines.clear()
        quick.clear()
        replayEpoch = null
        val editor = preferences.edit()
        cursorKey?.let(editor::remove)
        serverUrl?.let { editor.remove(sha256Hex(it)) }
        editor.apply()
    }

    private fun scheduleCursorSave() {
        handler.removeCallbacks(saveCursors)
        handler.postDelayed(saveCursors, 1_000L)
    }

    private fun persistCursors() {
        val key = cursorKey ?: return
        val marks = JSONObject()
        watermarks.forEach { (sid, seq) -> marks.put(sid, JSONObject().put("seq", seq).put("epoch", sessionEpochs[sid])) }
        preferences.edit().putString(key, JSONObject().put("epoch", replayEpoch).put("marks", marks).put("rooms", JSONObject(rooms.saved())).put("routines", JSONObject(routines.saved())).toString()).apply()
    }

    private fun loadCursors() {
        val data = cursorKey?.let { preferences.getString(it, null) } ?: return
        val root = runCatching { JSONObject(data) }.getOrNull() ?: return
        replayEpoch = root.optString("epoch").takeIf { it.isNotBlank() && it != "null" }
        root.optJSONObject("rooms")?.let { saved ->
            rooms.restore(saved.keys().asSequence().take(500).mapNotNull { id -> (saved.opt(id) as? Number)?.let { id to it.toLong() } }.toMap())
        }
        root.optJSONObject("routines")?.let { saved ->
            routines.restore(saved.keys().asSequence().take(200).mapNotNull { bot -> (saved.opt(bot) as? Number)?.let { bot to it.toDouble() } }.toMap())
        }
        val marks = root.optJSONObject("marks") ?: return
        val keys = marks.keys()
        while (keys.hasNext() && watermarks.size < 256) {
            val sid = keys.next()
            val entry = marks.optJSONObject(sid) ?: continue
            val seq = (entry.opt("seq") as? Number)?.toLong() ?: continue
            val epoch = entry.optString("epoch").takeIf { it.isNotBlank() && it != "null" } ?: continue
            if (sid.length <= 256 && seq >= 0) {
                watermarks[sid] = seq
                sessionEpochs[sid] = epoch
            }
        }
    }

    /** Asks for what the chat did since it was last heard; false when that cannot be asked. */
    private fun requestReplay(sessionId: String): Boolean {
        val baseline = sessionId !in replayCursors
        val (cursor, epoch) = replayCursors[sessionId] ?: (0L to (replayEpoch ?: return false))
        val id = nextReplayId--
        val params = JSONObject().put("session_id", sessionId).put("last_seen", cursor).put("replay_epoch", epoch)
        val request = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", "session.events.since").put("params", params)
        if (socket?.send(request.toString()) != true) return false
        replayRequests[id] = sessionId to baseline
        return true
    }

    /** False when attempt [gen] has no open socket or the frame could not be queued. */
    fun send(gen: Int, frame: String): Boolean {
        if (gen != this.gen) return false
        val request = runCatching { JSONObject(frame) }.getOrNull()?.takeIf { it.optString("method") == "session.resume" }
            ?: return socket?.send(frame) == true
        if (sessionAuthority) GatewayProtocol.adaptForSessionAuthority(request)
        request.put("hermes_android_quiet_watch", true)
        if (socket?.send(request.toString()) != true) return false
        (request.opt("id") as? Int)?.let { id ->
            request.optJSONObject("params")?.optString("session_id")?.let { following[id] = it }
            armDeadline("resume:$id", gen)
        }
        return true
    }

    private fun armDeadline(key: String, gen: Int) {
        clearDeadline(key)
        val deadline = Runnable {
            deadlines.remove(key)
            if (gen == this.gen) {
                socket?.cancel()
                deliver(WebappInput.MonitorClosed(gen))
            }
        }
        deadlines[key] = deadline
        handler.postDelayed(deadline, RESPONSE_TIMEOUT_MS)
    }

    private fun clearDeadline(key: String) {
        deadlines.remove(key)?.let(handler::removeCallbacks)
    }

    fun retryAfter(gen: Int, delayMs: Long) {
        if (gen != this.gen) return
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, delayMs)
    }

    fun stop() {
        handler.removeCallbacks(saveCursors)
        persistCursors()
        close(gen)
    }

    /** Ends attempt [gen]: cancels its mint, closes its socket and stops its timers. Idempotent. */
    fun close(gen: Int) {
        if (gen != this.gen) return
        // Fence callbacks already queued by this socket before clearing its state.
        this.gen = -1
        mintCall?.cancel()
        mintCall = null
        refreshCall?.cancel()
        refreshCall = null
        socket?.close(NORMAL_CLOSURE, null)
        socket = null
        handler.removeCallbacks(retry)
        handler.removeCallbacks(ping)
        handler.removeCallbacks(pollActive)
        deadlines.values.forEach(handler::removeCallbacks)
        deadlines.clear()
        replayRequests.clear()
        asked.clear()
        attached.clear()
        following.clear()
        val failed = answerDeadlines.keys.toList()
        answerDeadlines.values.forEach(handler::removeCallbacks)
        answerDeadlines.clear()
        failed.forEach { deliver(WebappInput.SendResult(it, false, uncertain = true)) }
    }

    /** Runs [input] on the handler thread; by then a newer attempt may have made it stale, which the reducer drops. */
    // Nous sign-in rotates its single-use refresh token on any request that refreshes, so a
    // refreshed cookie dropped here makes the page replay a spent token and lose the session.
    private fun keepCookies(responseGen: Int, response: Response) {
        val fresh = response.headers("Set-Cookie")
        if (fresh.isEmpty()) return
        val url = response.request.url.toString()
        handler.post {
            if (responseGen != this.gen) return@post
            runCatching {
                val jar = CookieManager.getInstance()
                fresh.forEach { jar.setCookie(url, it) }
                jar.flush()
                endpoint?.let { cookie = jar.getCookie(it.origin) }
            }
        }
    }

    private fun post(input: WebappInput) {
        handler.post { deliver(input) }
    }

    companion object {
        private const val PROTOCOL = "hermes-gateway-v1"
        private const val TICKET_PROTOCOL_PREFIX = "hermes-gateway-ticket."
        private const val NORMAL_CLOSURE = 1000
        internal const val ACTIVE_POLL_MS = 10_000L
        internal const val ACTIVE_POLL_IDLE_MS = 60_000L
        internal const val RESPONSE_TIMEOUT_MS = 30_000L
        /** The looks for running chats when the server says itself that something moved. */
        internal const val BACKSTOP_POLL_MS = 2 * 60_000L
        internal const val BACKSTOP_POLL_IDLE_MS = 10 * 60_000L
        /**
         * The server announces what moves in its own bot's chats and not always in those of the others. A question
         * waits a minute and a half, so they are looked at by themselves; no more often than the connection is kept
         * awake anyway while nobody looks at the phone.
         */
        internal const val OTHERS_POLL_MS = 15_000L
        internal const val OTHERS_POLL_IDLE_MS = 45_000L
        internal const val ROUTINES_MS = 60_000L
        /** Enough to find the last words of a chat behind the tools used for them. */
        private const val LAST_ROWS = 20
        /**
         * Seldom enough to let the phone's radio rest, often enough for the proxies that end a silent connection
         * after a minute. A server on the open network asks every 20 seconds by itself.
         */
        internal const val PING_INTERVAL_S = 45L
        internal const val SIGN_IN_LOOK_MS = 5 * 60_000L
        internal const val SIGN_IN_REFRESH_MS = 6 * 60 * 60 * 1_000L
        internal const val SIGN_IN_RETRY_BACKOFF_MS = 5 * 60 * 1_000L

        internal fun shouldRefreshSignIn(now: Long, refreshedAt: Long, lastAttemptAt: Long): Boolean =
            (now - refreshedAt >= SIGN_IN_REFRESH_MS) &&
                (lastAttemptAt == 0L || now - lastAttemptAt >= SIGN_IN_RETRY_BACKOFF_MS)

        internal fun activePollIntervalMs(interactive: Boolean, changeEvents: Boolean = false, others: Boolean = false): Long = when {
            changeEvents && others -> if (interactive) OTHERS_POLL_MS else OTHERS_POLL_IDLE_MS
            changeEvents -> if (interactive) BACKSTOP_POLL_MS else BACKSTOP_POLL_IDLE_MS
            interactive -> ACTIVE_POLL_MS
            else -> ACTIVE_POLL_IDLE_MS
        }

        /** The least time between two looks that changes on the server asked for. */
        internal fun changeGapMs(interactive: Boolean): Long = if (interactive) 4_000L else 30_000L

        /** The chats a `sessions.changed` names, by stored id; null when any chat may have moved. */
        internal fun changedChats(payload: JSONObject?): Set<String>? {
            val changes = payload?.optJSONArray("changes") ?: return null
            val ids = mutableSetOf<String>()
            for (index in 0 until changes.length()) {
                val change = changes.optJSONObject(index) ?: return null
                val named = change.optJSONArray("session_ids")
                if (change.optBoolean("full_refresh") || named == null) return null
                for (at in 0 until named.length()) (named.opt(at) as? String)?.let(ids::add)
            }
            return ids
        }

        /** The bots whose chats a `sessions.changed` is about, by profile; null when it does not say. */
        internal fun changedBots(payload: JSONObject?): Set<String>? =
            payload?.optJSONArray("profiles")?.let { names -> (0 until names.length()).mapNotNull { names.opt(it) as? String }.toSet() }

        /** The groups a `groups.changed` names; null when any may have moved. */
        internal fun changedRooms(payload: JSONObject?): Set<String>? =
            payload?.optJSONArray("room_ids")?.let { ids -> (0 until ids.length()).mapNotNull { ids.opt(it) as? String }.toSet() }

        internal fun isCurrentGeneration(eventGen: Int, activeGen: Int): Boolean = eventGen == activeGen

        internal fun answerTimeoutResult(id: RpcId): WebappInput.SendResult =
            WebappInput.SendResult(id, false, uncertain = true)
    }
}
