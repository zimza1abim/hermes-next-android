package com.hermeswebui.android.webapp

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.webapp.WebappEffect.Answer
import com.hermeswebui.android.webapp.WebappEffect.Cancel
import com.hermeswebui.android.webapp.WebappEffect.MonitorClose
import com.hermeswebui.android.webapp.WebappEffect.MonitorDial
import com.hermeswebui.android.webapp.WebappEffect.MonitorMint
import com.hermeswebui.android.webapp.WebappEffect.MonitorRetryAfter
import com.hermeswebui.android.webapp.WebappEffect.MonitorSend
import com.hermeswebui.android.webapp.WebappEffect.Post
import com.hermeswebui.android.webapp.WebappInput.Hello
import com.hermeswebui.android.webapp.WebappInput.Inbound
import com.hermeswebui.android.webapp.WebappInput.MonitorClosed
import com.hermeswebui.android.webapp.WebappInput.MonitorOpened
import com.hermeswebui.android.webapp.WebappInput.MonitorReceived
import com.hermeswebui.android.webapp.WebappInput.NetworkChanged
import com.hermeswebui.android.webapp.WebappInput.RetryDue
import com.hermeswebui.android.webapp.WebappInput.SendResult
import com.hermeswebui.android.webapp.WebappInput.TicketMinted
import com.hermeswebui.android.webapp.WebappInput.TrayAnswer
import com.hermeswebui.android.webapp.WebappInput.Visibility
import org.junit.Test

class GatewayMonitorTest {
    private val doc = DocId("doc-a")
    private val approvalId = RpcId.fromToken("\"srq-1\"")!!
    private val approval = GatewayEvent.ApprovalRequested("rt1", approvalId, "r1", "rm -rf build", null, null, ApprovalChoice.entries)
    private val runningInfo = GatewayEvent.SessionInfo("rt1", "k1", running = true, title = "Fix the build")
    private val idleInfo = GatewayEvent.SessionInfo("rt2", "k2", running = false, title = null)

    private fun reduceAll(inputs: List<WebappInput>, from: WebappState = WebappState(WebappBackgroundSettings())):
        Pair<WebappState, List<List<WebappEffect>>> {
        var state = from
        val effects = inputs.map { input -> WebappAlertReducer.reduce(state, input).let { (next, out) -> state = next; out } }
        return state to effects
    }

    private fun last(vararg inputs: WebappInput) = reduceAll(inputs.toList()).second.last()
    private fun stateAfter(vararg inputs: WebappInput) = reduceAll(inputs.toList()).first

    /** Hidden with a live document, the page having reported a running chat, monitor ticket minted and socket ready. */
    private val live = arrayOf(
        Hello(doc), Inbound(doc, 1, runningInfo), Inbound(doc, 1, idleInfo), Visibility(false),
        TicketMinted(1, "t"), MonitorOpened(1), MonitorReceived(1, MonitorFrame.Ready),
    )

    private fun snapshot(vararg open: GatewayEvent.PromptRequest, running: Boolean = true) =
        ResumeSnapshot("rt1", "k1", running, "Fix the build", open.toList())

    @Test
    fun `the monitor mints, dials, attaches and asks for capabilities in order`() {
        val (state, effects) = reduceAll(live.toList())
        assertThat(effects[3]).contains(MonitorMint(1))
        assertThat(effects[4]).containsExactly(MonitorDial(1, "t"))
        assertThat(effects[5]).isEmpty()
        assertThat(effects[6]).containsExactly(
            MonitorSend(1, GatewayProtocol.encodeCapabilities(1)),
            MonitorSend(1, GatewayProtocol.encodeResume(2, "k1")),
            MonitorSend(1, GatewayProtocol.encodeResume(3, "k2")),
        ).inOrder()
        assertThat(state.monitor.live!!.resuming).containsExactly(2, "k1", 3, "k2")
    }

    @Test
    fun `failures back off with growing delays and a ready socket resets the count`() {
        val minting = arrayOf(Hello(doc), Visibility(false))
        assertThat(last(*minting, TicketMinted(1, null))).containsExactly(MonitorRetryAfter(1, 1_000))
        assertThat(last(*minting, TicketMinted(1, null), RetryDue(1))).containsExactly(MonitorMint(2))
        assertThat(last(*minting, TicketMinted(1, null), RetryDue(1), TicketMinted(2, null))).containsExactly(MonitorRetryAfter(2, 2_000))
        assertThat(last(*minting, TicketMinted(1, "t"), MonitorClosed(1))).containsExactly(MonitorRetryAfter(1, 1_000))
        assertThat(last(*live, MonitorClosed(1))).containsExactly(MonitorRetryAfter(1, 1_000))
        assertThat((1..10).map(GatewayMonitorMachine::retryDelayMs).last()).isEqualTo(30_000)
        // A server that is off for the night is not looked for twice a minute until morning.
        val waits = (0..200).map(GatewayMonitorMachine::monitorDelayMs)
        assertThat(waits.take(12)).isEqualTo((0..11).map(GatewayMonitorMachine::retryDelayMs))
        assertThat(waits).isInOrder()
        assertThat(waits.last()).isEqualTo(GatewayMonitorMachine.LONG_WAIT_MS)
        assertThat(waits.runningFold(0L) { sum, wait -> sum + wait }.count { it <= 8 * 3_600_000L }).isLessThan(125)
    }

    @Test
    fun `sessions leaving the watch set rotate the shared socket, though not for the last few`() {
        val one = MonitorState(gen = 4, phase = MonitorPhase.Live(attached = mapOf("a" to "ra", "b" to "rb")))
        // An answer that is done costs no new connection.
        assertThat(GatewayMonitorMachine.reconcile(one, true, listOf("a")).second).isEmpty()
        val machine = one.copy(phase = MonitorPhase.Live(attached = listOf("a", "b", "c", "d", "e").associateWith { "r$it" }))
        val (next, effects) = GatewayMonitorMachine.reconcile(machine, true, listOf("a"))
        assertThat(next.phase).isEqualTo(MonitorPhase.Minting(0))
        assertThat(effects).containsExactly(MonitorClose(4), MonitorMint(5)).inOrder()
        assertThat(GatewayMonitorMachine.reconcile(machine, true, listOf("a"), allowRotation = false).second).isEmpty()
    }

    @Test
    fun `quiet watch fallback warns only for the current live monitor`() {
        assertThat(last(*live, MonitorReceived(1, MonitorFrame.QuietWatchFallback))
            .filterIsInstance<WebappEffect.QuietWatchFallback>()).hasSize(1)
        assertThat(last(*live, MonitorReceived(0, MonitorFrame.QuietWatchFallback))).isEmpty()
    }

    @Test
    fun `callbacks from an older attempt are dropped`() {
        val retried = arrayOf(Hello(doc), Visibility(false), TicketMinted(1, null), RetryDue(1))
        assertThat(last(*retried, TicketMinted(1, "stale"))).isEmpty()
        assertThat(last(*retried, RetryDue(1))).isEmpty()
        assertThat(last(*live, MonitorClosed(0))).isEmpty()
        assertThat(stateAfter(*live, MonitorReceived(0, MonitorFrame.Inbound(approval))).prompts).isEmpty()
    }

    @Test
    fun `a network change redials at once`() {
        assertThat(last(*live, NetworkChanged)).containsExactly(MonitorClose(1), MonitorMint(2)).inOrder()
        val backingOff = arrayOf(Hello(doc), Visibility(false), TicketMinted(1, null))
        assertThat(last(*backingOff, NetworkChanged)).containsExactly(MonitorMint(2))
        assertThat(last(Hello(doc), NetworkChanged)).isEmpty()
    }

    @Test
    fun `returning to the app closes the monitor and forgets what only it delivered`() {
        val attached = arrayOf(*live, MonitorReceived(1, MonitorFrame.Resumed(2, snapshot(approval))))
        val (state, effects) = reduceAll(listOf(*attached, Visibility(true)))
        assertThat(effects.last()).contains(MonitorClose(1))
        assertThat(state.monitor.phase).isEqualTo(MonitorPhase.Idle)
        assertThat(state.prompts).isEmpty()
    }

    @Test
    fun `the watch set is the page's chat, running chats and chats with open prompts`() {
        val base = WebappState(WebappBackgroundSettings())
        assertThat(WebappAlertReducer.watchSet(stateAfter(Hello(doc), Inbound(doc, 1, runningInfo), Inbound(doc, 1, idleInfo))))
            .containsExactly("k1", "k2")
        val other = GatewayEvent.SessionInfo("rt3", "k3", running = false, title = null)
        val notCurrent = stateAfter(Hello(doc), Inbound(doc, 1, other), Inbound(doc, 1, idleInfo))
        assertThat(WebappAlertReducer.watchSet(notCurrent)).containsExactly("k2")
        val prompted = stateAfter(
            Hello(doc), Inbound(doc, 1, other), Inbound(doc, 1, idleInfo),
            Inbound(doc, 1, GatewayEvent.ApprovalRequested("rt3", approvalId, null, null, null, null, ApprovalChoice.entries)),
        )
        assertThat(WebappAlertReducer.watchSet(prompted)).containsExactly("k3", "k2").inOrder()
        assertThat(WebappAlertReducer.watchSet(stateAfter(Hello(doc), Inbound(doc, 1, GatewayEvent.SessionTitled("rt9", "No id"))))).isEmpty()
        assertThat(WebappAlertReducer.watchSet(base)).isEmpty()
        val monitorInfo = stateAfter(*live, MonitorReceived(1, MonitorFrame.Inbound(GatewayEvent.SessionInfo("rt4", "k4", false, null))))
        assertThat(monitorInfo.pageSession).isEqualTo("rt2")
    }

    @Test
    fun `a refused resume is not retried on the same socket`() {
        val (state, effects) = reduceAll(listOf(*live, MonitorReceived(1, MonitorFrame.Resumed(2, null)), Inbound(doc, 1, runningInfo)))
        assertThat(state.monitor.live!!.refused).containsExactly("k1")
        assertThat(effects.last().filterIsInstance<MonitorSend>()).isEmpty()
    }

    @Test
    fun `the attach snapshot opens the session's waiting prompts and they post`() {
        val effects = last(*live, MonitorReceived(1, MonitorFrame.Resumed(2, snapshot(approval))))
        val alert = (effects.single() as Post).alert
        assertThat(alert.key).isEqualTo(approvalId.json)
        assertThat(alert.title).isEqualTo("Fix the build")
    }

    @Test
    fun `a prompt from both sockets alerts once and either socket's settlement clears it`() {
        val viaMonitor = MonitorReceived(1, MonitorFrame.Inbound(approval))
        val both = reduceAll(listOf(*live, Inbound(doc, 1, approval), viaMonitor))
        assertThat(both.second.dropLast(1).last().filterIsInstance<Post>()).hasSize(1)
        assertThat(both.second.last()).isEmpty()
        assertThat(both.first.prompts.getValue(approvalId).routes).containsExactly(PromptRoute.Page(1), PromptRoute.Monitor)

        val cancel = MonitorReceived(1, MonitorFrame.Inbound(GatewayEvent.RequestCancelled("rt1", approvalId)))
        assertThat(last(*live, Inbound(doc, 1, approval), cancel)).containsExactly(Cancel(GatewayAlertKind.APPROVAL, approvalId.json))
        assertThat(last(*live, viaMonitor, cancel, Inbound(doc, 1, approval))).isEmpty()
    }

    @Test
    fun `the snapshot drops prompts only the monitor was keeping`() {
        val other = GatewayEvent.ApprovalRequested("rt1", RpcId.fromToken("\"srq-2\"")!!, null, "ls", null, null, ApprovalChoice.entries)
        val attached = arrayOf(*live, MonitorReceived(1, MonitorFrame.Resumed(2, snapshot(approval))), Inbound(doc, 1, other))
        val reconnected = arrayOf(*attached, MonitorClosed(1), RetryDue(1), TicketMinted(2, "t2"), MonitorOpened(2), MonitorReceived(2, MonitorFrame.Ready))
        val state = stateAfter(*reconnected, MonitorReceived(2, MonitorFrame.Resumed(5, snapshot())))
        assertThat(state.prompts.keys).containsExactly(other.rpcId)
    }

    @Test
    fun `a tray answer goes on the monitor when it delivered the prompt, else on the page`() {
        val viaMonitor = MonitorReceived(1, MonitorFrame.Inbound(approval))
        val allow = TrayAnswer(AnswerTarget(approvalId), TrayReply.Decide(Decision.ALLOW))
        val frame = GatewayProtocol.encodeApprovalAnswer(approvalId, ApprovalChoice.ONCE)
        assertThat(last(*live, Inbound(doc, 1, approval), viaMonitor, allow).first()).isEqualTo(Answer(approvalId, frame, AnswerRoute.Monitor(1)))
        assertThat(last(*live, Inbound(doc, 2, approval), allow).filterIsInstance<Answer>().single().via).isEqualTo(AnswerRoute.Page(doc, 2))
        assertThat(last(*live, viaMonitor, MonitorClosed(1), allow).filterIsInstance<Post>().single().alert.note).isEqualTo(AlertNote.NOT_SENT)
        val pending = stateAfter(*live, viaMonitor, allow)
        assertThat(pending.prompts[approvalId]?.sending).isTrue()
        val ack = MonitorReceived(1, MonitorFrame.AnswerAck(approvalId, true))
        assertThat(stateAfter(*live, viaMonitor, allow, ack, viaMonitor).prompts).isEmpty()
    }

    @Test
    fun `a sign-in refused three times in a row stops the monitor until the app is shown`() {
        val hidden = arrayOf(Hello(doc), Inbound(doc, 1, runningInfo), Visibility(false))
        val refusedTwice = arrayOf(*hidden, TicketMinted(1, null, signedOut = true), RetryDue(1),
            TicketMinted(2, null, signedOut = true), RetryDue(2))
        assertThat(last(*refusedTwice)).contains(MonitorMint(3))
        val stopped = arrayOf(*refusedTwice, TicketMinted(3, null, signedOut = true))
        assertThat(last(*stopped)).containsExactly(WebappEffect.SignInNeeded)
        assertThat(stateAfter(*stopped).monitor.phase).isEqualTo(MonitorPhase.SignedOut)
        assertThat(last(*stopped, NetworkChanged)).isEmpty()
        assertThat(last(*stopped, Visibility(true), Visibility(false)).filterIsInstance<MonitorMint>()).isNotEmpty()
        val recovered = arrayOf(*hidden, TicketMinted(1, null, signedOut = true), RetryDue(1), TicketMinted(2, "t"))
        assertThat(stateAfter(*recovered).monitor.authFailures).isEqualTo(0)
    }

    @Test
    fun `an unconfirmed answer becomes answerable again when the reconnect shows the request still open`() {
        val fromMonitor = MonitorReceived(1, MonitorFrame.Inbound(approval))
        val allow = TrayAnswer(AnswerTarget(approvalId), TrayReply.Decide(Decision.ALLOW))
        val unconfirmed = arrayOf(*live, fromMonitor, allow, MonitorReceived(1, MonitorFrame.AnswerAck(approvalId, false)))
        assertThat(stateAfter(*unconfirmed).prompts[approvalId]?.answerUncertain).isTrue()
        val reconnected = arrayOf(*unconfirmed, MonitorClosed(1), RetryDue(1), TicketMinted(2, "t2"), MonitorOpened(2),
            MonitorReceived(2, MonitorFrame.Ready), MonitorReceived(2, MonitorFrame.Resumed(5, snapshot(approval))))
        val state = stateAfter(*reconnected)
        assertThat(state.prompts[approvalId]?.answerUncertain).isFalse()
        assertThat(WebappAlertReducer.promptAlerts(state).values.single().actions).isNotNull()
    }

    @Test
    fun `acknowledgement controls whether a submitted prompt is removed`() {
        val fromMonitor = MonitorReceived(1, MonitorFrame.Inbound(approval))
        val allow = TrayAnswer(AnswerTarget(approvalId), TrayReply.Decide(Decision.ALLOW))
        val beforeAck = stateAfter(*live, fromMonitor, allow)
        assertThat(beforeAck.prompts[approvalId]?.sending).isTrue()
        assertThat(WebappAlertReducer.promptAlerts(beforeAck)).isNotEmpty()
        val rejected = MonitorReceived(1, MonitorFrame.AnswerAck(approvalId, false))
        val rejectedState = stateAfter(*live, fromMonitor, allow, rejected)
        assertThat(rejectedState.prompts[approvalId]?.answerFailed).isTrue()
        val uncertain = WebappAlertReducer.promptAlerts(rejectedState).values.single()
        assertThat(uncertain.note).isEqualTo(AlertNote.UNCERTAIN)
        assertThat(uncertain.actions).isNull()
        assertThat(WebappAlertReducer.reduce(rejectedState, allow).second.filterIsInstance<Answer>()).isEmpty()
        val accepted = MonitorReceived(1, MonitorFrame.AnswerAck(approvalId, true))
        assertThat(stateAfter(*live, fromMonitor, allow, accepted).prompts).isEmpty()
    }

    @Test
    fun `a finished turn alerts once across the hand-off`() {
        val done = GatewayEvent.TurnEnded("rt1", TurnOutcome.COMPLETE, "All done", null, seq = 41)
        val attached = arrayOf(*live, MonitorReceived(1, MonitorFrame.Resumed(2, snapshot())))
        val fromMonitor = MonitorReceived(1, MonitorFrame.Inbound(done))
        assertThat(last(*attached, fromMonitor).filterIsInstance<Post>()).hasSize(1)
        assertThat(last(*attached, fromMonitor, Inbound(doc, 1, done))).isEmpty()
        assertThat(last(*attached, Inbound(doc, 1, done), fromMonitor)).isEmpty()
        assertThat(last(*attached, fromMonitor, MonitorClosed(1), Inbound(doc, 1, done))).isEmpty()
        assertThat(last(*attached, fromMonitor, Inbound(doc, 1, done.copy(seq = 42))).filterIsInstance<Post>()).hasSize(1)
    }

    @Test
    fun `without a seq the page's copy is dropped only for sessions the monitor covers`() {
        val done = GatewayEvent.TurnEnded("rt1", TurnOutcome.COMPLETE, "All done", null)
        val attached = arrayOf(*live, MonitorReceived(1, MonitorFrame.Resumed(2, snapshot())))
        assertThat(last(*attached, Inbound(doc, 1, done))).isEmpty()
        assertThat(last(*live, Inbound(doc, 1, done)).filterIsInstance<Post>()).hasSize(1)
        assertThat(last(*attached, Inbound(doc, 1, done.copy(sessionId = "rt2"))).filterIsInstance<Post>()).hasSize(1)
    }

    @Test
    fun `window-owned requests are declined only when the server counts declines`() {
        val window = MonitorReceived(1, MonitorFrame.WindowRequest(approvalId))
        assertThat(last(*live, window)).isEmpty()
        assertThat(last(*live, MonitorReceived(1, MonitorFrame.Capabilities(1, declinesNotShown = true)), window))
            .containsExactly(MonitorSend(1, GatewayProtocol.encodeNotShown(approvalId)))
    }

    @Test
    fun `a sign-in that is refused while the connection still stands is told in time, once`() {
        val refused = TicketMinted(1, null, signedOut = true)
        assertThat(last(*live, refused)).isEmpty()
        assertThat(last(*live, refused, refused, refused)).containsExactly(WebappEffect.SignInNeeded)
        assertThat(last(*live, refused, refused, refused, refused)).isEmpty()
        // News still comes over it.
        assertThat(stateAfter(*live, refused, refused, refused).monitor.phase).isInstanceOf(MonitorPhase.Live::class.java)
        assertThat(last(*live, refused, refused, TicketMinted(1, "t2"), refused)).isEmpty()
    }

    @Test
    fun `another bot's chat is asked for under that bot`() {
        val live = MonitorState(gen = 1, phase = MonitorPhase.Live())
        val (_, effects) = GatewayMonitorMachine.reconcile(live, want = true, watch = listOf("k1", "k2"), profileOf = { if (it == "k2") "nova" else null })
        val params = effects.map { org.json.JSONObject((it as MonitorSend).frame).getJSONObject("params") }
        assertThat(params.map { it.optString("session_id") to it.optString("profile") }).containsExactly("k1" to "", "k2" to "nova").inOrder()
        val seen = GatewayProtocol.parseActiveSessions(org.json.JSONObject("""{"sessions":[{"id":"a","session_key":"a","status":"waiting"}]}"""), "nova").single()
        assertThat(seen.profile to seen.running).isEqualTo("nova" to true)
    }

    private val asked = GatewayEvent.SessionInfo("rt9", "k9", running = true, title = null, profile = "nova")
    private fun attachedTo(running: Boolean) = ResumeSnapshot("rt9", "k9", running, "장보기", emptyList(), "nova")
    private fun connect(gen: Int) = arrayOf(TicketMinted(gen, "t"), MonitorOpened(gen), MonitorReceived(gen, MonitorFrame.Ready))
    private fun ended(seq: Long? = null, outcome: TurnOutcome = TurnOutcome.COMPLETE) =
        MonitorFrame.Inbound(GatewayEvent.TurnEnded("rt9", outcome, "우유와 달걀이요.", null, seq))
    private val nativeStart = arrayOf(WebappInput.KnownWebapp(true), Visibility(false))

    @Test
    fun `an answer that was over before the monitor reached its chat is asked for and told`() {
        // Asked in a chat of this phone without a connection: the monitor comes through only after the answer.
        val (state, effects) = reduceAll(listOf(*nativeStart, WebappInput.Noted(asked), TicketMinted(1, null), RetryDue(1), *connect(2),
            MonitorReceived(2, MonitorFrame.Resumed(2, attachedTo(running = false))), MonitorReceived(2, MonitorFrame.CaughtUp("rt9")), MonitorReceived(2, ended())))
        assertThat(effects.dropLast(2).flatten().filterIsInstance<WebappEffect.MonitorTell>()).isEmpty()
        assertThat(effects[effects.size - 2]).containsExactly(WebappEffect.MonitorTell(2, "rt9", "k9", "nova"))
        assertThat((effects.last().single() as Post).alert.body).isEqualTo("우유와 달걀이요.")
        assertThat(state.unheard).isEmpty()
    }

    @Test
    fun `an answer is told once when the connection went in its middle, by the replay or else by asking`() {
        val following = arrayOf<WebappInput>(*nativeStart, *connect(1), MonitorReceived(1, MonitorFrame.Inbound(asked)),
            MonitorReceived(1, MonitorFrame.Resumed(2, attachedTo(running = true))), MonitorReceived(1, MonitorFrame.CaughtUp("rt9")))
        assertThat(stateAfter(*following).unheard).isEmpty()
        val back = arrayOf<WebappInput>(*following, MonitorClosed(1), RetryDue(1), *connect(2))
        assertThat(stateAfter(*following, MonitorClosed(1)).unheard).containsExactly("k9")
        val resumed = MonitorReceived(2, MonitorFrame.Resumed(stateAfter(*back).monitor.live!!.resuming.keys.single(), attachedTo(running = false)))
        val caughtUp = MonitorReceived(2, MonitorFrame.CaughtUp("rt9"))
        // The server still had the end.
        val replayed = reduceAll(listOf(*back, resumed, MonitorReceived(2, ended(seq = 7)), caughtUp)).second
        assertThat(replayed.flatten().filterIsInstance<Post>()).hasSize(1)
        assertThat(replayed.last()).isEmpty()
        // It was started anew and had not. A list of chats that says so first changes nothing.
        val idle = MonitorReceived(2, MonitorFrame.Inbound(asked.copy(running = false)))
        assertThat(last(*back, idle, resumed, caughtUp)).containsExactly(WebappEffect.MonitorTell(2, "rt9", "k9", "nova"))
        // The connection went again before the answer to that: it is asked for over the next one.
        val again = stateAfter(*back, resumed, caughtUp, MonitorClosed(2))
        assertThat(WebappAlertReducer.watchSet(again)).containsExactly("k9")
    }

    @Test
    fun `an answer still being written, seen on screen or told by others is not asked for`() {
        fun told(vararg before: WebappInput, running: Boolean = false, chat: GatewayEvent.SessionInfo = asked, after: List<WebappInput> = emptyList()): List<WebappEffect> {
            val ready = arrayOf<WebappInput>(*nativeStart, WebappInput.Noted(chat), *before, *connect(1))
            val id = stateAfter(*ready).monitor.live!!.resuming.keys.singleOrNull() ?: return emptyList()
            return reduceAll(listOf(*ready, *after.toTypedArray(), MonitorReceived(1, MonitorFrame.Resumed(id, attachedTo(running))), MonitorReceived(1, MonitorFrame.CaughtUp("rt9")))).second.flatten()
                .filterIsInstance<WebappEffect.MonitorTell>()
        }
        assertThat(told()).hasSize(1)
        assertThat(told(running = true)).isEmpty()
        // The user looks at the chat, or did when it ended; leaving it in the middle counts again.
        assertThat(told(WebappInput.ShownElsewhere(setOf("rt9", "k9")))).isEmpty()
        val leave = WebappInput.ShownElsewhere(emptySet())
        assertThat(told(WebappInput.ShownElsewhere(setOf("rt9", "k9")), WebappInput.Noted(asked.copy(running = false)), leave)).isEmpty()
        assertThat(told(WebappInput.ShownElsewhere(setOf("rt9", "k9")), leave)).hasSize(1)
        // A group and a routine tell what came of it themselves.
        assertThat(told(chat = asked.copy(source = SessionFacts.GROUP_SOURCE))).isEmpty()
        assertThat(told(chat = asked.copy(source = SessionFacts.ROUTINE_SOURCE))).isEmpty()
        // The app itself was opened.
        assertThat(stateAfter(*nativeStart, WebappInput.Noted(asked), Visibility(true)).unheard).isEmpty()
        // The server has no such chat any more.
        val gone = stateAfter(*nativeStart, WebappInput.Noted(asked), *connect(1), MonitorReceived(1, MonitorFrame.Resumed(2, null)))
        assertThat(gone.unheard).isEmpty()
    }
}
