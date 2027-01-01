package com.hermeswebui.android.webapp

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.AssistantMarkdown
import com.hermeswebui.android.assistant.BotDirectory
import com.hermeswebui.android.assistant.ListPrefs
import com.hermeswebui.android.assistant.RoomController
import com.hermeswebui.android.assistant.RoomRoster
import com.hermeswebui.android.assistant.RoutineAlerts
import com.hermeswebui.android.notification.BotIdentity
import com.hermeswebui.android.notification.BotLine
import com.hermeswebui.android.notification.BotNotifications
import com.hermeswebui.android.core.security.sha256Hex
import com.hermeswebui.android.data.SettingsRepository
import com.hermeswebui.android.background.HermesKeepAliveService
import com.hermeswebui.android.background.HermesWatchdogJob
import com.hermeswebui.android.webui.HermesWebUiScripts
import org.json.JSONObject
import org.json.JSONArray

/**
 * The official Webapp in the background: keep-alive, renderer priority, network-change nudges, the
 * native gateway monitor, gateway alerts and tray answers. MainActivity feeds it visibility, document
 * starts, settings and intents; every decision comes from [WebappAlertReducer], and this class only
 * renders its effects.
 */
class WebappGatewayCoordinator private constructor(
    private val context: Context,
    initialSettings: WebappBackgroundSettings,
) {
    private val bridgeName = "HermesAndroidGateway"
    private var isTrustedSource: (Uri, Boolean) -> Boolean = { _, _ -> false }
    private var trustedPageOrigin: () -> String? = { null }
    private val repository = SettingsRepository(context)
    private val serverUrl: () -> String? = { repository.getSettings("", "").serverUrl }
    private var previousServerUrl = serverUrl()
    private val watchPrefs = context.getSharedPreferences("hermes_monitor_watch", Context.MODE_PRIVATE)
    private var lastWatchSnapshot: String? = null

    private var uiOwner: Any? = null

    fun attachUi(owner: Any, trusted: (Uri, Boolean) -> Boolean, origin: () -> String?) {
        uiOwner = owner
        isTrustedSource = trusted
        trustedPageOrigin = origin
        dispatch(WebappInput.KnownWebapp(isKnown()))
    }

    /** A restarted or boot-started service restores monitoring without an Activity or WebView. */
    fun startHeadless() {
        ensureReceiver()
        restoreWatch(ask = true)
        keepAliveRunning = true
        dispatch(WebappInput.KnownWebapp(isKnown()))
        dispatch(WebappInput.Visibility(false))
        if (!WebappAlertReducer.keepAlive(state)) stopKeepAliveService()
    }

    /**
     * The native chats are on screen and no page ever was in this process: opened from the icon after the app was
     * ended, they are all there is. Without this nothing would watch once they are left, and a service Android
     * brings back would find nothing to do and stop.
     */
    fun startBesideChats() {
        if (uiOwner != null || WebappAlertReducer.keepAlive(state)) return
        ensureReceiver()
        if (state.sessions.isEmpty()) restoreWatch(ask = false)
        dispatch(WebappInput.KnownWebapp(isKnown()))
        dispatch(WebappInput.Visibility(false))
    }

    /** Whether the background monitor is wanted now. */
    internal val monitoring: Boolean get() = WebappAlertReducer.keepAlive(state)

    /**
     * An answer began or ended in a chat of the native screens. The monitor would find it by looking, but not
     * before the next look: one that is left at once and answered quickly would never be told.
     */
    fun noteRunning(runtimeId: String, storedId: String, running: Boolean, profile: String?) {
        val known = state.sessions[runtimeId]
        if (known != null && known.storedId == storedId && known.running == running) return
        if (known == null && !running) return
        dispatch(WebappInput.Noted(GatewayEvent.SessionInfo(runtimeId, storedId, running, title = null, profile = profile)))
    }

    /** The service started on its own (a boot broadcast) while this process already runs: keep it only if wanted. */
    private fun adoptService() {
        if (WebappAlertReducer.keepAlive(state)) keepAliveRunning = true
        else if (!stopPending) stopKeepAliveService()
    }

    private fun isKnown(): Boolean = watchKey()?.let { watchPrefs.getBoolean(KNOWN_PREFIX + it, false) } == true

    private var connectedListener: (() -> Unit)? = null
    private var announcedDoc: Any? = null

    /** [listener] runs each time a Webapp page connects its gateway socket, which it does only when signed in. */
    fun onWebappConnected(listener: (() -> Unit)?) {
        connectedListener = listener
    }

    private fun announceConnected() {
        val doc = state.doc
        if (doc == announcedDoc) return
        announcedDoc = doc
        if (doc != null) connectedListener?.invoke()
    }

    /** Remembers that this server showed a Webapp document, so the next process needs no page to monitor it. */
    private fun rememberKnown() {
        if (knownSaved || !state.webappActive) return
        val key = watchKey() ?: return
        knownSaved = true
        watchPrefs.edit().putBoolean(KNOWN_PREFIX + key, true).apply()
    }

    /** Document-start and runtime tap script, built from the parser's own marker list. */
    val tapScript: String = HermesWebUiScripts.buildWebappGatewayTapScript(bridgeName, GatewayProtocol.WATCHED_MARKERS)

    private var state = WebappState(initialSettings)
    private var knownSaved = false
    private val pending = ArrayDeque<WebappInput>()
    private var dispatching = false

    private var webView: WebView? = null
    private var replyProxy: JavaScriptReplyProxy? = null
    private var proxyDoc: DocId? = null
    private var receiverRegistered = false
    private val pageAnswerTimeouts = mutableMapOf<RpcId, Runnable>()

    private val handler = Handler(Looper.getMainLooper())
    private var openRetry: Runnable? = null
    private var keepAliveRunning = false
    private var stopPending = false
    private val deferredStop = Runnable { stopKeepAliveService() }
    private val connectivity: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)
    private var networkWatch: NetworkWatch? = null
    /** Alerts posted (or cancelled, as null) during the current dispatch, by notification id. */
    private val trayChanges = mutableMapOf<Int, ShownAlert?>()
    private val largeIcon by lazy {
        val size = context.resources.getDimensionPixelSize(android.R.dimen.notification_large_icon_width)
        ContextCompat.getDrawable(context, R.drawable.hermes_agent_icon)?.toBitmap(size, size)
    }
    private val monitor = GatewayMonitorLink(
        context, handler,
        roomsRead = { RoomController.read },
        roomText = { room, text -> RoomRoster.of(room.members, BotDirectory.known(context), context.getString(R.string.room_mention_all)).toReader(text) },
        roomSpoke = { said -> said.member?.let { ListPrefs.noteSpeaker(context, said.sessionId, it) } },
        bots = { BotDirectory.known(context).map { it.name } },
        ownBot = { BotDirectory.known(context).firstOrNull { it.own }?.name },
        quietRoutine = { job, profile -> RoutineAlerts.isQuiet(context, job, profile) },
        deliver = ::dispatch,
    )
    /** The last words of each group in the tray, so its notification reads like the conversation. */
    private val groupLines = object : LinkedHashMap<String, List<BotLine>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<BotLine>>) = size > MAX_GROUPS
    }
    /** When each group last made a sound; a lively one does not ring for every word. */
    private val groupRang = mutableMapOf<String, Long>()
    /** What [persistWatch] last looked at, so an event that changed none of it costs nothing. */
    private var watchedFrom: List<Any?>? = null
    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = wakeWaiting()
    }
    private var screenWatched = false

    private val answerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val prompt = intent.getStringExtra(EXTRA_PROMPT)?.let(RpcId::fromToken) ?: return
            val reply = intent.getStringExtra(EXTRA_DECISION)
                ?.let { name -> Decision.entries.firstOrNull { it.name == name } }
                ?.let(TrayReply::Decide)
                ?: intent.getIntExtra(EXTRA_CHOICE, -1).takeIf { it >= 0 }?.let(TrayReply::Choose)
                ?: RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()?.let(TrayReply::Reply)
                ?: return
            dispatch(WebappInput.TrayAnswer(AnswerTarget(prompt), reply))
        }
    }

    /** Attaches the main WebView. After a renderer loss, call again with the replacement, then [onDocumentStarted]. */
    fun install(view: WebView) {
        webView = view
        // Keep the renderer important even while the app is on screen: a phone under memory pressure
        // otherwise reaps it first, and every reap is a page reload and a gateway reconnect.
        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        ensureReceiver()
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        runCatching {
            WebViewCompat.addWebMessageListener(view, bridgeName, setOf("*")) { _, message, origin, isMainFrame, proxy ->
                handler.post { onBridgeMessage(message.data, origin, isMainFrame, proxy) }
            }
        }
    }

    private fun ensureReceiver() {
        if (!receiverRegistered) {
            createChannels(context)
            ContextCompat.registerReceiver(
                context,
                answerReceiver,
                IntentFilter(ACTION_ANSWER).apply { addDataScheme(ANSWER_SCHEME) },
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
    }

    fun onVisibilityChanged(visible: Boolean) {
        dispatch(WebappInput.Visibility(visible))
        // The app on screen shows everything the tray says, and a summary can outlive the tapped child.
        if (visible) {
            // The monitor has stopped; discard its old cursor before the next background run.
            monitor.clearReplayCursors(serverUrl())
            forgetWatch()
            groupLines.clear()
            groupRang.clear()
            clearTray()
        }
    }

    /** The main frame started a new document; the old one and its sockets are gone. */
    fun onDocumentStarted() {
        replyProxy = null
        proxyDoc = null
        clearPageTimers()
        val currentServerUrl = serverUrl()
        if (currentServerUrl != previousServerUrl) {
            previousServerUrl = currentServerUrl
            knownSaved = false
            resetOriginsForServerChange()
            dispatch(WebappInput.ServerChanged)
            dispatch(WebappInput.KnownWebapp(isKnown()))
        } else dispatch(WebappInput.DocumentGone)
    }

    private fun clearPageTimers() {
        openRetry?.let(handler::removeCallbacks)
        openRetry = null
        pageAnswerTimeouts.values.forEach(handler::removeCallbacks)
        pageAnswerTimeouts.clear()
    }

    /** The assistant panel shows these chats (runtime and stored ids); empty when it closes. */
    fun setShownElsewhere(ids: Set<String>) {
        if (ids == state.shownElsewhere) return
        monitor.seen(state.shownElsewhere - ids)
        dispatch(WebappInput.ShownElsewhere(ids))
    }

    fun updateSettings(settings: WebappBackgroundSettings) {
        if (settings != state.settings) {
            dispatch(WebappInput.SettingsChanged(settings))
            HermesWatchdogJob.sync(context, wanted = settings.keepAlive && isKnownWebapp(context))
        }
    }

    /**
     * True for a Webapp notification tap, which brings the task forward and never loads a URL. An
     * alert tap also names its session, which the page is asked to open once the app is visible.
     */
    fun handleIntent(intent: Intent?): Boolean {
        if (intent?.action != HermesKeepAliveService.ACTION_OPEN_APP) return false
        intent.getStringExtra(HermesKeepAliveService.EXTRA_SESSION_ID)
            ?.takeIf { it.isNotBlank() && it.length <= MAX_SESSION_ID }
            ?.let { dispatch(WebappInput.FocusRequested(it)) }
        intent.getStringExtra(HermesKeepAliveService.EXTRA_OPEN_STORED_ID)
            ?.takeIf { it.isNotBlank() && it.length <= MAX_SESSION_ID }
            ?.let { dispatch(WebappInput.OpenRequested(it)) }
        return true
    }

    /** The durable id of a session the monitor saw, which is what a chat is opened by. */
    fun storedIdOf(sessionId: String): String? = state.sessions[sessionId]?.storedId

    /** The stored ids of the chats the monitor knows an answer is being written in. Main thread only. */
    fun runningStoredIds(): Set<String> = state.sessions.values.filter { it.running }.mapNotNull { it.storedId }.toSet()

    /** Detach the Activity without taking down the background monitor. */
    fun dispose(owner: Any) {
        if (uiOwner !== owner) return
        uiOwner = null
        onDocumentStarted()
        isTrustedSource = { _, _ -> false }
        trustedPageOrigin = { null }
        webView = null
    }

    private fun onBridgeMessage(data: String?, origin: Uri, isMainFrame: Boolean, proxy: JavaScriptReplyProxy) {
        if (!isTrustedSource(origin, isMainFrame)) return
        val input = WebappBridgeEnvelope.parse(data) ?: return
        val messageDoc = runCatching { JSONObject(data ?: return).optString("doc") }.getOrNull()
        if (input !is WebappInput.Hello && messageDoc != state.doc?.value) return
        val answerId = when (input) {
            is WebappInput.PageAck -> input.rpcId
            is WebappInput.SendResult -> input.rpcId
            else -> null
        }
        answerId?.let { pageAnswerTimeouts.remove(it)?.let(handler::removeCallbacks) }
        dispatch(input)
        val doc = state.doc
        if (doc != null && input.docId() == doc) {
            replyProxy = proxy
            proxyDoc = doc
        }
    }

    private fun dispatch(input: WebappInput) {
        pending.addLast(input)
        if (dispatching) return
        dispatching = true
        try {
            while (pending.isNotEmpty()) {
                val (next, effects) = WebappAlertReducer.reduce(state, pending.removeFirst())
                state = next
                effects.forEach(::execute)
            }
            if (trayChanges.isNotEmpty()) refreshGroups(trayChanges.toMap())
            persistWatch()
            rememberKnown()
            announceConnected()
        } finally {
            trayChanges.clear()
            dispatching = false
        }
    }

    private fun watchKey(): String? = serverUrl()?.takeIf { it.isNotBlank() }?.let(::sha256Hex)

    private fun persistWatch() {
        if (state.visible || !(state.webappActive || state.known)) return
        val from = listOf(state.sessions, state.prompts, state.pageSession, state.unheard)
        if (watchedFrom?.let { it[0] === from[0] && it[1] === from[1] && it[2] == from[2] && it[3] == from[3] } == true) return
        watchedFrom = from
        val key = watchKey() ?: return
        val ids = WebappAlertReducer.watchSet(state).toSet()
        val rows = JSONArray()
        state.sessions.forEach { (runtime, facts) ->
            if (facts.storedId in ids) rows.put(
                JSONObject().put("runtime", runtime).put("stored", facts.storedId).put("profile", facts.profile)
                    .put("awaited", facts.running || facts.storedId in state.unheard)
            )
        }
        val data = rows.toString()
        if (lastWatchSnapshot == "$key:$data") return
        lastWatchSnapshot = "$key:$data"
        watchPrefs.edit().putString(key, data).apply()
    }

    /** What was awaited until now is on screen; a later process has nothing of it to tell. */
    private fun forgetWatch() {
        watchedFrom = null
        lastWatchSnapshot = null
        watchKey()?.let { watchPrefs.edit().remove(it).apply() }
    }

    /**
     * The chats an earlier process followed. [ask]: an answer that was awaited then and is over by now is told. Who
     * opened the app by hand finds it in the list instead, perhaps days later.
     */
    private fun restoreWatch(ask: Boolean) {
        val data = watchKey()?.let { watchPrefs.getString(it, null) } ?: return
        val rows = runCatching { JSONArray(data) }.getOrNull() ?: return
        val sessions = linkedMapOf<String, SessionFacts>()
        for (i in 0 until minOf(rows.length(), WebappState.MAX_SESSIONS)) {
            val row = rows.optJSONObject(i) ?: continue
            val runtime = row.optString("runtime").takeIf { it.isNotBlank() && it.length <= MAX_SESSION_ID } ?: continue
            val stored = row.optString("stored").takeIf { it.isNotBlank() && it.length <= MAX_SESSION_ID } ?: continue
            val profile = row.optString("profile").takeIf { it.isNotBlank() && it.length <= MAX_SESSION_ID }
            sessions[runtime] = SessionFacts(storedId = stored, running = ask && row.optBoolean("awaited"), profile = profile)
        }
        state = state.copy(sessions = sessions)
    }

    private fun execute(effect: WebappEffect) {
        when (effect) {
            is WebappEffect.Post -> post(effect.alert, effect.update)
            is WebappEffect.Cancel -> {
                val id = effect.kind.notificationId(effect.key)
                NotificationManagerCompat.from(context).cancel(GatewayAlertKind.ALERT_TAG, id)
                trayChanges[id] = null
            }
            is WebappEffect.Answer -> when (val via = effect.via) {
                is AnswerRoute.Page -> sendOnPage(via, effect)
                is AnswerRoute.Monitor -> if (!monitor.sendAnswer(via.gen, effect.rpcId, effect.frame)) {
                    dispatch(WebappInput.SendResult(effect.rpcId, false))
                }
            }
            WebappEffect.QuietWatchFallback ->
                notifyWarning(R.string.webapp_quiet_fallback_title, R.string.webapp_quiet_fallback_body, QUIET_WARNING_ID)
            WebappEffect.SignInNeeded ->
                notifyWarning(R.string.webapp_signin_needed_title, R.string.webapp_signin_needed_body, SIGNIN_WARNING_ID)
            is WebappEffect.KeepAlive -> keepAlive(effect.on)
            is WebappEffect.MonitorMint -> {
                val url = serverUrl()
                monitor.mint(effect.gen, url, url?.let { runCatching { CookieManager.getInstance().getCookie(it) }.getOrNull() })
            }
            is WebappEffect.MonitorDial -> monitor.dial(effect.gen, effect.ticket)
            is WebappEffect.MonitorSend -> if (!monitor.send(effect.gen, effect.frame)) {
                dispatch(WebappInput.MonitorClosed(effect.gen))
            }
            is WebappEffect.MonitorTell -> monitor.tellEnd(effect.gen, effect.sessionId, effect.storedId, effect.profile)
            is WebappEffect.MonitorClose -> monitor.close(effect.gen)
            is WebappEffect.MonitorRetryAfter -> {
                // Without a network there is nobody to ask; its return is told by [networkWatch].
                val offline = networkWatch != null && runCatching { connectivity?.activeNetwork == null }.getOrDefault(false)
                monitor.retryAfter(effect.gen, if (offline) maxOf(effect.delayMs, GatewayMonitorMachine.LONG_WAIT_MS) else effect.delayMs)
            }
            // Posted so it runs after the activity resumes and the WebView is shown again.
            is WebappEffect.FocusSession -> handler.post { focusSession(effect.sessionId) }
            is WebappEffect.OpenChat -> handler.post { openChat(effect.storedId, attempt = 0) }
        }
    }

    /**
     * Shows a stored chat by setting the Webapp's hash route, in place and without a reload. The page may
     * still be loading (the app was just started for this), and a booting Webapp restores the chat it
     * remembers over the route. So it is tried until the Webapp document is there, then checked once a
     * second and set again until the route has stayed put for [OPEN_STABLE_CHECKS] checks in a row.
     */
    private fun openChat(storedId: String, attempt: Int, stable: Int = 0) {
        openRetry?.let(handler::removeCallbacks)
        openRetry = null
        fun again(delayMs: Long, stableNow: Int) {
            if (attempt >= OPEN_ATTEMPTS) return
            val retry = Runnable { openChat(storedId, attempt + 1, stableNow) }
            openRetry = retry
            handler.postDelayed(retry, delayMs)
        }
        val view = webView
        val origin = trustedPageOrigin()
        if (view == null || origin == null) return again(OPEN_RETRY_MS, 0)
        view.evaluateJavascript(
            HermesWebUiScripts.buildOriginGuardedRuntimeScript(origin, HermesWebUiScripts.buildWebappOpenChatScript(storedId))
        ) { result ->
            when (result) {
                "\"same\"" -> if (stable + 1 < OPEN_STABLE_CHECKS) again(OPEN_CONFIRM_MS, stable + 1)
                "\"set\"" -> again(OPEN_CONFIRM_MS, 0)
                else -> again(OPEN_RETRY_MS, 0)
            }
        }
    }

    /** Runs the page's own notification click for the session, which opens it in place without a reload. */
    private fun focusSession(sessionId: String) {
        val view = webView ?: return
        val origin = trustedPageOrigin() ?: return
        view.evaluateJavascript(
            HermesWebUiScripts.buildOriginGuardedRuntimeScript(
                origin,
                HermesWebUiScripts.buildWebappFocusSessionScript(sessionId)
            ),
            null
        )
    }

    /** Hands the answer to the tap, which reports `sent` or `sendFailed` for the request id. */
    private fun sendOnPage(via: AnswerRoute.Page, effect: WebappEffect.Answer) {
        val proxy = replyProxy.takeIf { proxyDoc == via.doc }
        val message = JSONObject()
            .put("t", "send")
            .put("doc", via.doc.value)
            .put("sock", via.sock)
            .put("key", effect.rpcId.json)
            .put("frame", JSONObject(effect.frame).apply { if (!has("method")) put("hermes_android_ack", true) }.toString())
            .toString()
        val sent = proxy != null && runCatching { proxy.postMessage(message) }.isSuccess
        if (!sent) dispatch(WebappInput.SendResult(effect.rpcId, ok = false))
        else {
            pageAnswerTimeouts.remove(effect.rpcId)?.let(handler::removeCallbacks)
            val timeout = Runnable {
                pageAnswerTimeouts.remove(effect.rpcId)
                dispatch(WebappInput.SendResult(effect.rpcId, ok = false, uncertain = true))
            }
            pageAnswerTimeouts[effect.rpcId] = timeout
            handler.postDelayed(timeout, 30_000L)
        }
    }

    private fun keepAlive(on: Boolean) {
        handler.removeCallbacks(deferredStop)
        stopPending = !on
        if (on) {
            if (!keepAliveRunning) {
                keepAliveRunning = HermesKeepAliveService.start(context)
                if (!keepAliveRunning) postWarning(context, R.string.webapp_background_stopped_title,
                    R.string.webapp_background_stopped_body, STOPPED_WARNING_ID)
            }
            watchNetwork()
        } else if (state.visible) {
            // Not at once: a screen-off launch shows the app for an instant, and Android refuses to
            // start the service again from the background that follows.
            handler.postDelayed(deferredStop, VISIBLE_STOP_GRACE_MS)
        } else {
            // Hidden, but the document went away (a reload in the background). A new document
            // usually follows within seconds, and a hidden app may not be allowed to start again.
            handler.postDelayed(deferredStop, KEEP_ALIVE_STOP_GRACE_MS)
        }
    }

    private fun stopKeepAliveService() {
        stopPending = false
        keepAliveRunning = false
        HermesKeepAliveService.stop(context)
        networkWatch?.let { watch ->
            watch.cancel()
            runCatching { connectivity?.unregisterNetworkCallback(watch) }
        }
        networkWatch = null
        if (screenWatched) runCatching { context.unregisterReceiver(screenOn) }
        screenWatched = false
    }

    /** A connection that waits for its next try tries now: the phone was picked up, or its network is free again. */
    private fun wakeWaiting() {
        if (state.monitor.phase is MonitorPhase.Backoff) dispatch(WebappInput.NetworkChanged)
    }

    private fun watchNetwork() {
        if (!screenWatched) screenWatched = runCatching { ContextCompat.registerReceiver(context, screenOn, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED) }.isSuccess
        if (networkWatch != null) return
        val manager = connectivity ?: return
        val watch = NetworkWatch(manager.activeNetwork)
        if (runCatching { manager.registerDefaultNetworkCallback(watch, handler) }.isSuccess) networkWatch = watch
    }

    /** Tells a live gateway document that the network changed, so it redials now instead of after its throttled timers. */
    private fun nudgeOnline() {
        val view = webView ?: return
        if (state.doc == null) return
        val origin = trustedPageOrigin() ?: return
        view.evaluateJavascript(
            HermesWebUiScripts.buildOriginGuardedRuntimeScript(origin, HermesWebUiScripts.webappOnlineNudgeScript),
            null
        )
    }

    /** Default-network callback, live only while keep-alive runs, so it outlives the monitor. Callbacks arrive on [handler]. */
    private inner class NetworkWatch(initial: Network?) : ConnectivityManager.NetworkCallback() {
        private val identity = NetworkIdentity(initial)
        private var latest: Network? = initial
        private val settle = Runnable {
            if (identity.settle(latest)) {
                nudgeOnline()
                dispatch(WebappInput.NetworkChanged)
            }
        }

        override fun onAvailable(network: Network) {
            latest = network
            debounce()
        }

        override fun onLost(network: Network) {
            if (network != latest) return
            latest = null
            debounce()
        }

        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            if (!blocked) wakeWaiting()
        }

        fun cancel() = handler.removeCallbacks(settle)

        private fun debounce() {
            handler.removeCallbacks(settle)
            handler.postDelayed(settle, NETWORK_SETTLE_MS)
        }
    }

    private fun clearTray() {
        val manager = NotificationManagerCompat.from(context)
        runCatching { context.getSystemService(NotificationManager::class.java)?.activeNotifications }.getOrNull()
            ?.filter { it.tag == GatewayAlertKind.ALERT_TAG || it.tag == SUMMARY_TAG || it.tag == QUIET_WARNING_TAG }
            ?.forEach { manager.cancel(it.tag, it.id) }
    }

    private fun notifyWarning(titleRes: Int, bodyRes: Int, id: Int) {
        if (!state.visible) postWarning(context, titleRes, bodyRes, id)
    }

    /** A chat's origin never changes, so each stored id is looked up once. */
    private val origins = object : LinkedHashMap<String, AlertOrigin?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AlertOrigin?>) = size > MAX_ORIGINS
    }
    /** Alerts held while their chat's origin is being read, by stored id. */
    private val originReads = mutableMapOf<String, MutableList<Alert>>()
    private val originHandles = mutableMapOf<String, SignInGate.Handle>()
    private var serverGen = 0L

    private fun resetOriginsForServerChange() {
        serverGen++
        originHandles.values.forEach { it.cancel() }
        originHandles.clear()
        origins.clear()
        originReads.clear()
    }

    /**
     * Posts [alert], a finished or failed task on its chat's origin channel (Telegram, OpenBot) when it
     * has one. An unknown origin is read from the server first; a failed read posts on the kind's channel.
     * A bot's hidden session of a group posts nothing: the group tells what it wrote.
     */
    private fun post(alert: Alert, update: Boolean) {
        if (update || alert.kind.isPrompt || alert.kind == GatewayAlertKind.GROUP_MESSAGE || alert.kind == GatewayAlertKind.ROUTINE) return notify(alert, update)
        val facts = state.sessions[alert.sessionId]
        val stored = facts?.storedId ?: alert.sessionId
        // A chat of another bot is only found under that bot.
        val scope = (facts?.profile ?: BotDirectory.ownerOf(stored))?.let { "?profile=" + Uri.encode(it) }.orEmpty()
        if (origins.containsKey(stored)) return notify(alert, false, origins[stored])
        originReads[stored]?.let { it += alert; return }
        val url = serverUrl()
        val endpoint = url?.let(MonitorEndpoint::from) ?: return notify(alert, false)
        val requestServerGen = serverGen
        originReads[stored] = mutableListOf(alert)
        originHandles[stored] = SignInGate.getJson(endpoint, "/api/sessions/" + Uri.encode(stored) + scope, url) { row ->
            handler.post {
                if (requestServerGen != serverGen) return@post
                originHandles.remove(stored)
                val source = row?.optString("source")?.ifBlank { null }
                if (source == SessionFacts.GROUP_SOURCE) {
                    // The answer ended before the list of live chats told whose session it is.
                    originReads.remove(stored).orEmpty().map { it.sessionId }.distinct().forEach { id ->
                        dispatch(WebappInput.Noted(GatewayEvent.SessionInfo(id, stored, running = null, title = null, source = source)))
                    }
                    return@post
                }
                val origin = row?.let {
                    AlertOrigin.of(source, it.optString("created_source").ifBlank { null })
                }
                if (row != null) origins[stored] = origin
                originReads.remove(stored).orEmpty().forEach { held -> if (!state.visible && !state.isShownElsewhere(held.sessionId)) notify(held, false, origin) }
                if (!dispatching && trayChanges.isNotEmpty()) {
                    refreshGroups(trayChanges.toMap())
                    trayChanges.clear()
                }
            }
        }
    }

    /** The bot of a chat: what the server said, else what the chats list knows. */
    private fun botOf(sessionId: String, named: String? = null): BotIdentity? {
        val facts = state.sessions[sessionId]
        val profile = named ?: facts?.profile ?: BotDirectory.ownerOf(facts?.storedId ?: sessionId) ?: return null
        return runCatching { BotNotifications.identity(context, profile) }.getOrNull()
    }

    // [HermesKeepAliveService.canPostNotifications] is asked first.
    @SuppressLint("MissingPermission")
    private fun notify(alert: Alert, update: Boolean, origin: AlertOrigin? = null) {
        val channel = origin?.channelId ?: alert.kind.channelId
        // A channel the user turned off posts nothing, so it must not count as shown for the summaries either.
        if (origin != null && runCatching {
                context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(channel)?.importance
            }.getOrNull() == NotificationManager.IMPORTANCE_NONE
        ) return
        if (!HermesKeepAliveService.canPostNotifications(context)) return
        val id = alert.kind.notificationId(alert.key)
        if (update && !isShown(id)) return
        val title = alert.title ?: context.getString(R.string.app_name)
        val reason = context.getString(alert.reason.labelRes)
        val subText = alert.note?.let { "$reason · ${context.getString(it.labelRes)}" } ?: reason
        val group = alert.kind == GatewayAlertKind.GROUP_MESSAGE
        val bot = if (group) senderOf(alert) else botOf(alert.sessionId, alert.bot)
        // Neither the bot nor a word of the chat shows on a locked screen.
        val publicVersion = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(reason)
            .build()
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.brand_sky))
            .setLargeIcon(largeIcon)
            .setContentTitle(title)
            .setSubText(subText)
            .setOnlyAlertOnce(update)
            .setContentIntent(
                HermesKeepAliveService.openAppIntent(context, alert.sessionId, alert.kind.notificationId(alert.key),
                    storedId = state.sessions[alert.sessionId]?.storedId ?: alert.sessionId.takeIf { alert.kind == GatewayAlertKind.ROUTINE }, profile = bot?.profile, room = alert.sessionId.takeIf { group })
            )
            .setAutoCancel(true)
            .setCategory(if (alert.kind.isPrompt) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
            .setPriority(
                if (alert.kind.importance >= NotificationManager.IMPORTANCE_HIGH) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setGroup(AlertGroups.key(alert.sessionId))
        alert.body?.let { body -> builder.setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body)) }
        if (group && bot != null) {
            val words = alert.body
            val lines = if (words == null) listOf(BotLine(bot, reason, System.currentTimeMillis()))
            // What was swiped away or opened is not said again.
            else (groupLines[alert.sessionId].orEmpty().takeIf { isShown(id) }.orEmpty() + BotLine(bot, words, System.currentTimeMillis())).takeLast(GROUP_LINES).also { groupLines[alert.sessionId] = it }
            builder.setSubText(null).setCategory(NotificationCompat.CATEGORY_MESSAGE)
            BotNotifications.dressGroup(context, builder, alert.title, lines)
            // Bots answer each other quickly; while the group is still in the tray only the first word of a while rings.
            val now = System.currentTimeMillis()
            if (isShown(id) && now - (groupRang[alert.sessionId] ?: 0L) < GROUP_QUIET_MS) builder.setSilent(true) else groupRang[alert.sessionId] = now
        } else if (bot != null) {
            // The bot's name takes the title's place, so the chat's goes beside the reason. With previews off
            // the bot is still named, but nothing it wrote is.
            val chat = if (alert.kind == GatewayAlertKind.ROUTINE) alert.title else state.sessions[alert.sessionId]?.title?.let(WebappAlertReducer::unmarked)?.takeIf { alert.title == it }
            builder.setSubText(listOfNotNull(chat, subText).joinToString(" · "))
            if (!alert.kind.isPrompt) builder.setCategory(NotificationCompat.CATEGORY_MESSAGE)
            // What a bot says is written with marks for bold and code; a command is shown as it would run.
            BotNotifications.dress(context, builder, bot, alert.body?.let { if (alert.kind.isPrompt) it else AssistantMarkdown.unmarked(it) } ?: reason)
        }
        when (val actions = alert.actions) {
            is AlertActions.Decide -> {
                builder.addAction(
                    NotificationCompat.Action.Builder(0, context.getString(R.string.alert_action_allow), decisionIntent(actions.target, Decision.ALLOW))
                        .setAuthenticationRequired(true)
                        .build()
                )
                builder.addAction(
                    NotificationCompat.Action.Builder(0, context.getString(R.string.alert_action_deny), decisionIntent(actions.target, Decision.DENY)).build()
                )
            }
            // A clarify answer can steer the agent as much as Allow, so each needs an unlocked device.
            is AlertActions.Choose -> actions.choices.forEachIndexed { index, choice ->
                builder.addAction(
                    NotificationCompat.Action.Builder(0, choice, choiceIntent(actions.target, index))
                        .setAuthenticationRequired(true)
                        .build()
                )
            }
            is AlertActions.Reply -> builder.addAction(
                NotificationCompat.Action.Builder(0, context.getString(R.string.alert_action_reply), replyIntent(actions.target))
                    .setAuthenticationRequired(true)
                    .setAllowGeneratedReplies(false)
                    .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel(context.getString(R.string.alert_action_reply_hint)).build())
                    .build()
            )
            null -> Unit
        }
        val posted = runCatching {
            NotificationManagerCompat.from(context).notify(GatewayAlertKind.ALERT_TAG, id, builder.build())
        }.isSuccess
        if (posted) {
            trayChanges[id] = ShownAlert(
                id, AlertGroups.key(alert.sessionId), title, digest(subText, alert.body), channel,
                System.currentTimeMillis(),
            )
        }
    }

    /** Who wrote a group's message: a bot of this server, or one of another machine that is only known by name. */
    private fun senderOf(alert: Alert): BotIdentity? = runCatching {
        alert.bot?.let { BotNotifications.identity(context, it) } ?: BotNotifications.stranger(alert.author?.ifBlank { null } ?: return null)
    }.getOrNull()

    /** Whether alert [id] is in the tray, counting this dispatch's own posts and cancels. */
    private fun isShown(id: Int): Boolean {
        if (id in trayChanges) return trayChanges[id] != null
        return runCatching {
            context.getSystemService(NotificationManager::class.java)?.activeNotifications
                ?.any { it.tag == GatewayAlertKind.ALERT_TAG && it.id == id }
        }.getOrNull() == true
    }

    /**
     * Posts or withdraws per-session summaries. The tray is read back from Android, overlaid with this
     * dispatch's own posts and cancels, which Android may not have applied yet.
     */
    private fun refreshGroups(changes: Map<Int, ShownAlert?>) {
        if (!HermesKeepAliveService.canPostNotifications(context)) return
        val active = runCatching {
            context.getSystemService(NotificationManager::class.java)?.activeNotifications?.toList()
        }.getOrNull().orEmpty()
        val shown = active.filter { it.tag == GatewayAlertKind.ALERT_TAG }.mapNotNull { it.toShownAlert() }.associateBy { it.id }
        val touched = changes.mapNotNullTo(mutableSetOf()) { (id, alert) -> (alert ?: shown[id])?.group }
        val summarized = active.filter { it.tag == SUMMARY_TAG }.mapNotNullTo(mutableSetOf()) { it.notification.group }
        val plan = AlertGroups.plan((shown + changes).values.filterNotNull(), summarized, touched)
        plan.cancel.forEach { group -> NotificationManagerCompat.from(context).cancel(SUMMARY_TAG, AlertGroups.summaryId(group)) }
        plan.post.forEach(::notifySummary)
    }

    @SuppressLint("MissingPermission")
    private fun notifySummary(summary: GroupSummary) {
        val text = context.resources.getQuantityString(R.plurals.webapp_alert_summary_count, summary.count, summary.count)
        val publicVersion = NotificationCompat.Builder(context, summary.channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .build()
        val style = NotificationCompat.InboxStyle().setSummaryText(text)
        summary.lines.forEach(style::addLine)
        val bot = botOf(summary.sessionId)
        val notification = NotificationCompat.Builder(context, summary.channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.brand_sky))
            .setLargeIcon(bot?.let(BotNotifications::round) ?: largeIcon)
            .setContentTitle(bot?.name ?: summary.title)
            .setContentText(text)
            .setStyle(style)
            .setGroup(summary.group)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                HermesKeepAliveService.openAppIntent(context, summary.sessionId, AlertGroups.summaryId(summary.group),
                    storedId = state.sessions[summary.sessionId]?.storedId, profile = bot?.profile)
            )
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(SUMMARY_TAG, AlertGroups.summaryId(summary.group), notification)
        }
    }

    private fun decisionIntent(target: AnswerTarget, decision: Decision): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            answerIntent(target, decision.name).putExtra(EXTRA_DECISION, decision.name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun choiceIntent(target: AnswerTarget, index: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            answerIntent(target, "choice-$index").putExtra(EXTRA_CHOICE, index),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** The only mutable answer intent: Android writes the typed text into it. It stays package-scoped. */
    private fun replyIntent(target: AnswerTarget): PendingIntent {
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(
            context, 0, answerIntent(target, "reply"), PendingIntent.FLAG_UPDATE_CURRENT or mutable
        )
    }

    private fun answerIntent(target: AnswerTarget, slot: String): Intent =
        Intent(ACTION_ANSWER)
            .setPackage(context.packageName)
            // Distinct data per prompt and action keeps Android from reusing another prompt's PendingIntent.
            .setData(
                Uri.Builder().scheme(ANSWER_SCHEME).authority(ANSWER_AUTHORITY)
                    .appendPath(target.rpcId.json).appendPath(slot).build()
            )
            .putExtra(EXTRA_PROMPT, target.rpcId.json)

    companion object {
        private var shared: WebappGatewayCoordinator? = null

        @Synchronized
        fun obtain(context: Context): WebappGatewayCoordinator = shared ?: run {
            val app = context.applicationContext
            HermesWatchdogJob.sync(app)
            WebappGatewayCoordinator(app, SettingsRepository(app).getWebappBackgroundSettings()).also { shared = it }
        }

        /** Whether this process already has a coordinator, which manages the keep-alive service itself. */
        @Synchronized
        fun isRunning(): Boolean = shared != null

        @Synchronized
        fun restoreService(context: Context) {
            val existing = shared
            if (existing == null) obtain(context).startHeadless() else existing.adoptService()
        }

        /** Whether a process with no Activity (after boot or an app update) should start monitoring. */
        fun wantsHeadlessStart(context: Context): Boolean =
            SettingsRepository(context.applicationContext).getWebappBackgroundSettings().keepAlive && isKnownWebapp(context)

        /** Whether the configured server showed a Webapp document before: its gateway can be used without a page. */
        fun isKnownWebapp(context: Context): Boolean {
            val app = context.applicationContext
            val url = SettingsRepository(app).getSettings("", "").serverUrl.takeIf { it.isNotBlank() } ?: return false
            return app.getSharedPreferences("hermes_monitor_watch", Context.MODE_PRIVATE).getBoolean(KNOWN_PREFIX + sha256Hex(url), false)
        }

        /** A notice that background alerts are degraded or stopped; opening the app clears it. */
        @SuppressLint("MissingPermission")
        fun postWarning(context: Context, titleRes: Int, bodyRes: Int, id: Int) {
            if (!HermesKeepAliveService.canPostNotifications(context)) return
            createChannels(context)
            val body = context.getString(bodyRes)
            val notification = NotificationCompat.Builder(context, QUIET_WARNING_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(titleRes))
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(HermesKeepAliveService.openAppIntent(context))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(QUIET_WARNING_TAG, id, notification) }
        }

        const val STOPPED_WARNING_ID = 20_024
        private const val MAX_ORIGINS = 200
        private const val MAX_GROUPS = 20
        private const val GROUP_LINES = 6
        private const val GROUP_QUIET_MS = 60_000L
        /** A chat handed over by the assistant: up to 60 tries, half a second apart until the page is there. */
        private const val OPEN_ATTEMPTS = 60
        private const val OPEN_RETRY_MS = 500L
        private const val OPEN_CONFIRM_MS = 1_000L
        private const val OPEN_STABLE_CHECKS = 4
        private const val KNOWN_PREFIX = "known:"

        const val ACTION_ANSWER = "com.hermeswebui.android.action.WEBAPP_ANSWER"
        private const val ANSWER_SCHEME = "hermes-webapp-answer"
        private const val ANSWER_AUTHORITY = "prompt"
        private const val EXTRA_PROMPT = "com.hermeswebui.android.extra.WEBAPP_PROMPT"
        private const val EXTRA_DECISION = "com.hermeswebui.android.extra.WEBAPP_DECISION"
        private const val EXTRA_CHOICE = "com.hermeswebui.android.extra.WEBAPP_CHOICE"
        private const val KEY_REPLY = "com.hermeswebui.android.extra.WEBAPP_REPLY"
        private const val KEEP_ALIVE_STOP_GRACE_MS = 15_000L
        private const val VISIBLE_STOP_GRACE_MS = 5_000L
        private const val NETWORK_SETTLE_MS = 1_000L
        private const val MAX_SESSION_ID = 256
        private const val SUMMARY_TAG = "hermes.webapp.summary"
        private const val QUIET_WARNING_TAG = "hermes.webapp.quiet_fallback"
        private const val QUIET_WARNING_CHANNEL = "hermes_webapp_compatibility"
        private const val QUIET_WARNING_ID = 20_022
        private const val SIGNIN_WARNING_ID = 20_023

        private fun StatusBarNotification.toShownAlert(): ShownAlert? {
            val group = notification.group ?: return null
            val extras = notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val reason = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
            val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            return ShownAlert(id, group, title, digest(reason, body), notification.channelId, postTime)
        }

        /** A summary line: the reason, then the body's first line when previews show one. */
        private fun digest(reason: String, body: String?): String {
            val first = body?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
            return if (first == null) reason else "$reason · $first"
        }

        private val AlertNote.labelRes: Int
            get() = when (this) {
                AlertNote.NOT_SENT -> R.string.webapp_answer_not_sent
                AlertNote.UNCERTAIN -> R.string.webapp_answer_uncertain
            }

        private val AlertReason.labelRes: Int
            get() = when (this) {
                AlertReason.COMPLETE -> R.string.webapp_alert_complete
                AlertReason.ERROR -> R.string.webapp_alert_error
                AlertReason.INTERRUPTED -> R.string.webapp_alert_interrupted
                AlertReason.APPROVAL -> R.string.webapp_alert_approval
                AlertReason.QUESTION -> R.string.webapp_alert_question
                AlertReason.BACKGROUND -> R.string.webapp_alert_background
                AlertReason.GROUP -> R.string.webapp_alert_group
                AlertReason.ROUTINE -> R.string.alert_kind_routine
            }

        /** One channel per [GatewayAlertKind] and per [AlertOrigin], plus the keep-alive channel, grouped as "Hermes Agent". */
        fun createChannels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannelGroup(
                NotificationChannelGroup(HermesKeepAliveService.CHANNEL_GROUP_ID, "Hermes Agent")
            )
            manager.createNotificationChannel(
                NotificationChannel(QUIET_WARNING_CHANNEL, context.getString(R.string.alert_channel_problems), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.alert_channel_problems_detail)
                    group = HermesKeepAliveService.CHANNEL_GROUP_ID
                }
            )
            GatewayAlertKind.entries.forEach { kind ->
                manager.createNotificationChannel(
                    NotificationChannel(kind.channelId, context.getString(kind.label), kind.importance).apply {
                        description = context.getString(kind.summary)
                        group = HermesKeepAliveService.CHANNEL_GROUP_ID
                    }
                )
            }
            AlertOrigin.entries.forEach { origin ->
                manager.createNotificationChannel(
                    NotificationChannel(origin.channelId, context.getString(origin.label), origin.importance).apply {
                        description = context.getString(origin.summary)
                        group = HermesKeepAliveService.CHANNEL_GROUP_ID
                    }
                )
            }
            HermesKeepAliveService.ensureChannel(context)
        }

        private fun WebappInput.docId(): DocId? = when (this) {
            is WebappInput.PageAck -> doc
            is WebappInput.Hello -> doc
            is WebappInput.Inbound -> doc
            is WebappInput.Responded -> doc
            is WebappInput.SocketClosed -> doc
            else -> null
        }
    }
}
