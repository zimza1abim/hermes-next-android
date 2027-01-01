package com.hermeswebui.android.webapp

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.hermeswebui.android.webapp.WebappEffect.Cancel
import com.hermeswebui.android.webapp.WebappEffect.FocusSession
import com.hermeswebui.android.webapp.WebappEffect.KeepAlive
import com.hermeswebui.android.webapp.WebappEffect.Post
import com.hermeswebui.android.webapp.WebappEffect.Answer
import com.hermeswebui.android.webapp.WebappInput.DocumentGone
import com.hermeswebui.android.webapp.WebappInput.FocusRequested
import com.hermeswebui.android.webapp.WebappInput.Hello
import com.hermeswebui.android.webapp.WebappInput.Inbound
import com.hermeswebui.android.webapp.WebappInput.Responded
import com.hermeswebui.android.webapp.WebappInput.SendResult
import com.hermeswebui.android.webapp.WebappInput.SettingsChanged
import com.hermeswebui.android.webapp.WebappInput.SocketClosed
import com.hermeswebui.android.webapp.WebappInput.TrayAnswer
import com.hermeswebui.android.webapp.WebappInput.Visibility
import org.junit.Test

class WebappAlertReducerTest {
    private val doc = DocId("doc-a")
    private val approvalId = RpcId.fromToken("7")!!
    private val approvalKey = approvalId.json
    private val approval = GatewayEvent.ApprovalRequested(
        "s1", approvalId, "r1", "rm -rf build", "Delete build output", "terminal", ApprovalChoice.entries,
    )
    private val clarifyId = RpcId.fromToken("9")!!
    private val clarifyKey = clarifyId.json
    private val clarify = GatewayEvent.ClarifyRequested("s1", clarifyId, listOf(ClarifyQuestion("q1", "Which branch?")))
    private val completed = GatewayEvent.TurnEnded("s1", TurnOutcome.COMPLETE, "All done", null)

    /** Runs inputs in order and returns the final state plus the effects of the last input. */
    private fun run(
        vararg inputs: WebappInput,
        from: WebappState = WebappState(WebappBackgroundSettings()),
    ): Pair<WebappState, List<WebappEffect>> {
        var state = from
        var last = emptyList<WebappEffect>()
        inputs.forEach { input -> WebappAlertReducer.reduce(state, input).let { (next, effects) -> state = next; last = effects } }
        return state to last
    }

    /** The last input's effects, without the monitor's connection effects (pinned in GatewayMonitorTest). */
    private fun effectsOf(vararg inputs: WebappInput) = run(*inputs).second.filterNot { it.isMonitorEffect() }

    private fun WebappEffect.isMonitorEffect() = this is WebappEffect.MonitorMint || this is WebappEffect.MonitorDial ||
        this is WebappEffect.MonitorSend || this is WebappEffect.MonitorClose || this is WebappEffect.MonitorRetryAfter

    private fun allEffects(vararg inputs: WebappInput): List<WebappEffect> {
        var state = WebappState(WebappBackgroundSettings())
        return inputs.flatMap { input -> WebappAlertReducer.reduce(state, input).also { state = it.first }.second }
    }

    private val hidden = arrayOf(Hello(doc), Visibility(false))

    @Test
    fun `keep-alive runs only while enabled, hidden and a gateway document is live`() {
        assertThat(effectsOf(Visibility(false))).isEmpty()
        assertThat(run(Hello(doc), Visibility(false)).second).containsExactly(KeepAlive(true), WebappEffect.MonitorMint(1))
        assertThat(run(Hello(doc), Visibility(false), Visibility(true)).second)
            .containsExactly(KeepAlive(false), WebappEffect.MonitorClose(1))
        assertThat(effectsOf(Visibility(false), Hello(doc))).containsExactly(KeepAlive(true))
        assertThat(effectsOf(*hidden, Visibility(true))).containsExactly(KeepAlive(false))
        assertThat(effectsOf(*hidden, DocumentGone)).isEmpty()
        assertThat(effectsOf(*hidden, SettingsChanged(WebappBackgroundSettings(keepAlive = false))))
            .containsExactly(KeepAlive(false))
        assertThat(
            run(Hello(doc), Visibility(false), from = WebappState(WebappBackgroundSettings(keepAlive = false))).second
        ).isEmpty()
    }

    @Test
    fun `a server known as a Webapp keeps alive without a live document until the server changes`() {
        assertThat(effectsOf(Visibility(false))).isEmpty()
        assertThat(effectsOf(WebappInput.KnownWebapp(true), Visibility(false))).containsExactly(KeepAlive(true))
        // Shown, a new document starts loading, and the app is left before the page says hello.
        assertThat(allEffects(*hidden, Visibility(true), DocumentGone, Visibility(false)).filterIsInstance<KeepAlive>())
            .containsExactly(KeepAlive(true), KeepAlive(false), KeepAlive(true)).inOrder()
        assertThat(effectsOf(*hidden, WebappInput.ServerChanged)).containsExactly(KeepAlive(false))
    }

    @Test
    fun `a bot's words in a group are told once, by the group, unless it is on screen`() {
        val live = arrayOf(WebappInput.KnownWebapp(true), Visibility(false), WebappInput.TicketMinted(1, "t"), WebappInput.MonitorOpened(1), WebappInput.MonitorReceived(1, MonitorFrame.Ready))
        fun said(seq: Long, text: String = "표를 만들었어요") = WebappInput.MonitorReceived(1, MonitorFrame.Inbound(GatewayEvent.GroupMessage("room", "제품 회의", "nova", "nova", "m1", "Nova", text, seq)))
        val alert = effectsOf(*live, said(7)).filterIsInstance<Post>().single().alert
        assertThat(alert).isEqualTo(Alert(GatewayAlertKind.GROUP_MESSAGE, "room", "room", AlertReason.GROUP, "제품 회의", "표를 만들었어요", null, bot = "nova", author = "Nova"))
        assertThat(effectsOf(*live, said(7), said(7))).isEmpty()
        assertThat(effectsOf(*live, said(7), said(8))).hasSize(1)
        assertThat(effectsOf(*live, WebappInput.ShownElsewhere(setOf("room")), said(7))).isEmpty()
        assertThat(effectsOf(*live, SettingsChanged(WebappBackgroundSettings(disabled = setOf(GatewayAlertKind.GROUP_MESSAGE))), said(7))).isEmpty()
        val hiddenText = effectsOf(*live, SettingsChanged(WebappBackgroundSettings(showPreview = false)), said(7)).filterIsInstance<Post>().single().alert
        assertThat(hiddenText.title).isNull()
        assertThat(hiddenText.body).isNull()
        assertThat(hiddenText.bot).isEqualTo("nova")
    }

    @Test
    fun `a bot's hidden session of a group tells nothing by itself, but still asks`() {
        val member = GatewayEvent.SessionInfo("s1", storedId = "stored-1", running = true, title = null, profile = "nova", source = "bot_room")
        val later = GatewayEvent.SessionInfo("s1", storedId = null, running = true, title = "Group: room")
        listOf(
            completed,
            GatewayEvent.TurnEnded("s1", TurnOutcome.ERROR, null, "Timed out"),
            GatewayEvent.TurnEnded("s1", TurnOutcome.INTERRUPTED, null, null),
            GatewayEvent.BackgroundCompleted("s1", "Done"),
        ).forEach { ended ->
            assertWithMessage("$ended").that(effectsOf(*hidden, Inbound(doc, 1, member), Inbound(doc, 1, later), Inbound(doc, 1, ended))).isEmpty()
        }
        // Nobody else would ask for it: the approval of a bot in a group still reaches the tray.
        assertThat((effectsOf(*hidden, Inbound(doc, 1, member), Inbound(doc, 1, approval)).single() as Post).alert.kind).isEqualTo(GatewayAlertKind.APPROVAL)
        // A chat of its own is told as before, and so is one whose source is learned only after its first answer.
        assertThat(effectsOf(*hidden, Inbound(doc, 1, member.copy(source = "local")), Inbound(doc, 1, completed)).single()).isInstanceOf(Post::class.java)
        val noted = WebappInput.Noted(GatewayEvent.SessionInfo("s1", storedId = "stored-1", running = null, title = null, source = "bot_room"))
        assertThat(effectsOf(*hidden, Inbound(doc, 1, completed), noted, Inbound(doc, 1, completed))).isEmpty()
    }

    @Test
    fun `a routine's run is told by the routine, and by its chat only once somebody was there`() {
        val run = GatewayEvent.SessionInfo("s1", storedId = "stored-1", running = true, title = "아침 · Jan 01 20:12", profile = "nova", source = "cron")
        listOf(completed, GatewayEvent.TurnEnded("s1", TurnOutcome.COMPLETE, "[SILENT]", null), GatewayEvent.TurnEnded("s1", TurnOutcome.ERROR, null, "Timed out")).forEach { ended ->
            assertWithMessage("$ended").that(effectsOf(*hidden, Inbound(doc, 1, run), Inbound(doc, 1, ended))).isEmpty()
        }
        assertThat((effectsOf(*hidden, Inbound(doc, 1, run), Inbound(doc, 1, approval)).single() as Post).alert.kind).isEqualTo(GatewayAlertKind.APPROVAL)
        val been = arrayOf(WebappInput.ShownElsewhere(setOf("stored-1")), WebappInput.ShownElsewhere(emptySet()))
        assertThat(effectsOf(*hidden, Inbound(doc, 1, run), *been, Inbound(doc, 1, completed)).filterIsInstance<Post>()).hasSize(1)
    }

    @Test
    fun `a chat of the native screens is followed as soon as it is asked something`() {
        val live = arrayOf(WebappInput.KnownWebapp(true), Visibility(false), WebappInput.TicketMinted(1, "t"), WebappInput.MonitorOpened(1), WebappInput.MonitorReceived(1, MonitorFrame.Ready))
        val asked = WebappInput.Noted(GatewayEvent.SessionInfo("run", "chat", running = true, title = null, profile = "nova"))
        val (state, effects) = run(*live, asked)
        assertThat(effects.filterIsInstance<WebappEffect.MonitorSend>().single().frame).contains("\"session_id\":\"chat\"")
        assertThat(WebappAlertReducer.watchSet(state)).containsExactly("chat")
        // It says nothing about what a page shows, and is no answer by itself.
        assertThat(state.pageSession).isNull()
        assertThat(effects.filterIsInstance<Post>()).isEmpty()
        // Over before the monitor was there: nothing is left to follow for who saw it, else it is still asked how it ended.
        val over = WebappInput.Noted(GatewayEvent.SessionInfo("run", "chat", running = false, title = null))
        assertThat(WebappAlertReducer.watchSet(run(*live, WebappInput.ShownElsewhere(setOf("run", "chat")), asked, over).first)).isEmpty()
        assertThat(WebappAlertReducer.watchSet(run(*live, asked, over).first)).containsExactly("chat")
    }

    @Test
    fun `keep-alive is emitted only on transitions`() {
        assertThat(effectsOf(*hidden, Hello(doc))).isEmpty()
        assertThat(effectsOf(*hidden, Hello(DocId("doc-b")))).isEmpty()
        assertThat(effectsOf(*hidden, Visibility(false))).isEmpty()
        assertThat(allEffects(*hidden, Visibility(true), Visibility(false)).filterIsInstance<KeepAlive>())
            .containsExactly(KeepAlive(true), KeepAlive(false), KeepAlive(true)).inOrder()
    }

    @Test
    fun `one-shot alerts post only while hidden and enabled`() {
        assertThat(effectsOf(Hello(doc), Inbound(doc, 1, completed))).isEmpty()
        val posted = effectsOf(*hidden, Inbound(doc, 1, completed)).single() as Post
        assertThat(posted.alert).isEqualTo(Alert(GatewayAlertKind.TURN_COMPLETE, "s1", "s1", AlertReason.COMPLETE, "All done", "All done", null))
        val disabled = WebappBackgroundSettings(disabled = setOf(GatewayAlertKind.TURN_COMPLETE))
        assertThat(effectsOf(*hidden, SettingsChanged(disabled), Inbound(doc, 1, completed))).isEmpty()
    }

    @Test
    fun `an alert names the bot its chat belongs to, also when a later report leaves it out`() {
        val info = GatewayEvent.SessionInfo("s1", storedId = "stored-1", running = true, title = null, profile = "abd2-122")
        val later = GatewayEvent.SessionInfo("s1", storedId = null, running = true, title = "가격표")
        assertThat((effectsOf(*hidden, Inbound(doc, 1, info), Inbound(doc, 1, later), Inbound(doc, 1, completed)).single() as Post).alert.bot).isEqualTo("abd2-122")
        // With previews off nothing of the chat is in the alert; whose it is still is.
        val quiet = effectsOf(*hidden, SettingsChanged(WebappBackgroundSettings(showPreview = false)), Inbound(doc, 1, info), Inbound(doc, 1, completed)).single() as Post
        assertThat(quiet.alert.title).isNull()
        assertThat(quiet.alert.body).isNull()
        assertThat(quiet.alert.bot).isEqualTo("abd2-122")
        assertThat((effectsOf(*hidden, Inbound(doc, 1, completed)).single() as Post).alert.bot).isNull()
    }

    @Test
    fun `the chat an assistant panel shows stays out of the tray until the panel closes`() {
        val shown = WebappInput.ShownElsewhere(setOf("s1"))
        assertThat(effectsOf(*hidden, shown, Inbound(doc, 1, completed))).isEmpty()
        assertThat(effectsOf(*hidden, shown, Inbound(doc, 1, approval))).isEmpty()
        // An approval still open when the panel closes reaches the tray then.
        assertThat(effectsOf(*hidden, shown, Inbound(doc, 1, approval), WebappInput.ShownElsewhere(emptySet())).single())
            .isInstanceOf(Post::class.java)
        // Matched by stored id too: the monitor's events carry its own runtime id.
        val info = GatewayEvent.SessionInfo("s1", storedId = "stored-1", running = true, title = null)
        assertThat(effectsOf(*hidden, Inbound(doc, 1, info), WebappInput.ShownElsewhere(setOf("stored-1")), Inbound(doc, 1, completed))).isEmpty()
        assertThat(effectsOf(*hidden, WebappInput.ShownElsewhere(setOf("other")), Inbound(doc, 1, completed)).single())
            .isInstanceOf(Post::class.java)
    }

    @Test
    fun `opening a chat takes what the tray says of it away, whichever id the screen knows it by`() {
        val info = GatewayEvent.SessionInfo("s1", storedId = "stored-1", running = true, title = null)
        val told = arrayOf(*hidden, Inbound(doc, 1, info), Inbound(doc, 1, completed))
        val effects = effectsOf(*told, WebappInput.ShownElsewhere(setOf("stored-1")))
        assertThat(effects).contains(Cancel(GatewayAlertKind.TURN_COMPLETE, "s1"))
        assertThat(effects).contains(Cancel(GatewayAlertKind.TURN_FAILED, "s1"))
        assertThat(effectsOf(*hidden, WebappInput.ShownElsewhere(setOf("room")))).contains(Cancel(GatewayAlertKind.GROUP_MESSAGE, "room"))
        // Leaving it, or opening another, leaves the tray alone.
        assertThat(effectsOf(*told, WebappInput.ShownElsewhere(emptySet()))).isEmpty()
        assertThat(effectsOf(*told, WebappInput.ShownElsewhere(setOf("other")))).doesNotContain(Cancel(GatewayAlertKind.TURN_COMPLETE, "s1"))
        // A question still waits for its answer in the chat; only the news go.
        assertThat(effects.filterIsInstance<Cancel>().none { it.kind.isPrompt }).isTrue()
    }

    @Test
    fun `a chat handed over by the assistant opens once the app is visible, with or without a live document`() {
        val open = WebappInput.OpenRequested("stored-1")
        val asked = WebappEffect.OpenChat("stored-1")
        // The app is on screen: at once, even before any gateway document has announced itself.
        assertThat(effectsOf(open)).containsExactly(asked)
        assertThat(effectsOf(Hello(doc), open)).containsExactly(asked)
        // Hidden: only when the app is shown, and only once.
        assertThat(effectsOf(*hidden, open)).isEmpty()
        assertThat(effectsOf(*hidden, open, Visibility(true)).filterIsInstance<WebappEffect.OpenChat>()).containsExactly(asked)
        assertThat(effectsOf(*hidden, open, Visibility(true), Visibility(false), Visibility(true)).filterIsInstance<WebappEffect.OpenChat>()).isEmpty()
    }

    @Test
    fun `failed and interrupted turns and background tasks use their own kinds`() {
        val failed = GatewayEvent.TurnEnded("s1", TurnOutcome.ERROR, "partial", "boom")
        val stopped = GatewayEvent.TurnEnded("s1", TurnOutcome.INTERRUPTED, null, null)
        val background = GatewayEvent.BackgroundCompleted("s2", "Report ready")
        fun alertFor(event: GatewayEvent) = (effectsOf(*hidden, Inbound(doc, 1, event)).single() as Post).alert
        assertThat(alertFor(failed)).isEqualTo(Alert(GatewayAlertKind.TURN_FAILED, "s1", "s1", AlertReason.ERROR, "boom", "boom", null))
        assertThat(alertFor(stopped)).isEqualTo(Alert(GatewayAlertKind.TURN_FAILED, "s1", "s1", AlertReason.INTERRUPTED, null, null, null))
        assertThat(alertFor(background))
            .isEqualTo(Alert(GatewayAlertKind.BACKGROUND_COMPLETE, "s2", "s2", AlertReason.BACKGROUND, "Report ready", "Report ready", null))
    }

    @Test
    fun `an alert tells a file by its name, a command as it would run`() {
        val done = GatewayEvent.TurnEnded("s1", TurnOutcome.COMPLETE, "다 됐어\nMEDIA:/home/bot/out/report.pdf", null)
        assertThat((effectsOf(*hidden, Inbound(doc, 1, done)).single() as Post).alert.body).isEqualTo("다 됐어 report.pdf")
        assertThat((effectsOf(*hidden, Inbound(doc, 1, approval)).single() as Post).alert.body).isEqualTo("rm -rf build")
    }

    @Test
    fun `preview off strips the body and the chat title`() {
        val noPreview = SettingsChanged(WebappBackgroundSettings(showPreview = false))
        val titled = Inbound(doc, 1, GatewayEvent.SessionTitled("s1", "Fix the build"))
        val turn = (effectsOf(*hidden, titled, noPreview, Inbound(doc, 1, completed)).single() as Post).alert
        assertThat(turn.title).isNull()
        assertThat(turn.body).isNull()
        val prompt = (effectsOf(*hidden, titled, noPreview, Inbound(doc, 1, approval)).single() as Post).alert
        assertThat(prompt.title).isNull()
        assertThat(prompt.body).isNull()

        val withTitle = (effectsOf(*hidden, titled, Inbound(doc, 1, completed)).single() as Post).alert
        assertThat(withTitle.title).isEqualTo("Fix the build")
        assertThat(withTitle.reason).isEqualTo(AlertReason.COMPLETE)
    }

    @Test
    fun `the title is the chat title, else the detail's first line, else none`() {
        assertThat(WebappAlertReducer.alertTitle("Fix the build", "Done", preview = true)).isEqualTo("Fix the build")
        assertThat(WebappAlertReducer.alertTitle(null, "\n  \n  First line  \nsecond", preview = true)).isEqualTo("First line")
        assertThat(WebappAlertReducer.alertTitle(" ", "Done", preview = true)).isEqualTo("Done")
        assertThat(WebappAlertReducer.alertTitle("비타민 · #b8dc", "Done", preview = true)).isEqualTo("비타민")
        assertThat(WebappAlertReducer.unmarked("예산 · 2026")).isEqualTo("예산 · 2026")
        assertThat(WebappAlertReducer.unmarked("아침 인사 · Jan 01 20:14")).isEqualTo("아침 인사")
        // Also when the title is learned only after the alert.
        val late = GatewayEvent.SessionTitled("s1", "비타민 · #b8dc")
        assertThat(effectsOf(*hidden, Inbound(doc, 1, completed), Inbound(doc, 1, late)).filterIsInstance<Post>().last().alert.title).isEqualTo("비타민")
        assertThat(WebappAlertReducer.alertTitle(null, " \n ", preview = true)).isNull()
        assertThat(WebappAlertReducer.alertTitle(null, null, preview = true)).isNull()
        assertThat(WebappAlertReducer.alertTitle("Fix the build", "Done", preview = false)).isNull()
        val long = WebappAlertReducer.alertTitle(null, "x".repeat(200), preview = true)!!
        assertThat(long).hasLength(WebappAlertReducer.MAX_TITLE)
        assertThat(long).endsWith("…")
    }

    @Test
    fun `a title that arrives later updates shown alerts in place`() {
        val titled = Inbound(doc, 1, GatewayEvent.SessionTitled("s1", "Fix the build"))
        val effects = effectsOf(*hidden, Inbound(doc, 1, completed), Inbound(doc, 1, approval), titled)
        assertThat(effects).containsExactly(
            Post(Alert(GatewayAlertKind.TURN_COMPLETE, "s1", "s1", AlertReason.COMPLETE, "Fix the build", "All done", null), update = true),
            Post(
                Alert(
                    GatewayAlertKind.APPROVAL, approvalKey, "s1", AlertReason.APPROVAL, "Fix the build",
                    "rm -rf build", AlertActions.Decide(AnswerTarget(approvalId)),
                ),
                update = true,
            ),
        )
        assertThat(effectsOf(*hidden, Inbound(doc, 1, completed), titled, titled)).isEmpty()
        assertThat(effectsOf(*hidden, Inbound(doc, 1, completed), Inbound(doc, 1, GatewayEvent.SessionTitled("s2", "Other")))).isEmpty()
        val noPreview = SettingsChanged(WebappBackgroundSettings(showPreview = false))
        assertThat(effectsOf(*hidden, noPreview, Inbound(doc, 1, completed), titled)).isEmpty()
    }

    @Test
    fun `turning preview off re-posts open prompts without their detail`() {
        val effects = effectsOf(*hidden, Inbound(doc, 1, approval), SettingsChanged(WebappBackgroundSettings(showPreview = false)))
        assertThat((effects.single() as Post).alert.body).isNull()
    }

    @Test
    fun `an approval shows with an answer target while hidden`() {
        val alert = (effectsOf(*hidden, Inbound(doc, 1, approval)).single() as Post).alert
        assertThat(alert).isEqualTo(
            Alert(GatewayAlertKind.APPROVAL, approvalKey, "s1", AlertReason.APPROVAL, "rm -rf build", "rm -rf build", AlertActions.Decide(AnswerTarget(approvalId)))
        )
        val question = (effectsOf(*hidden, Inbound(doc, 1, clarify)).single() as Post).alert
        assertThat(question).isEqualTo(
            Alert(GatewayAlertKind.CLARIFY, clarifyKey, "s1", AlertReason.QUESTION, "Which branch?", "Which branch?", AlertActions.Reply(AnswerTarget(clarifyId)))
        )
    }

    @Test
    fun `return cancels open prompts and leaving again re-posts them`() {
        val open = arrayOf(*hidden, Inbound(doc, 1, approval))
        assertThat(effectsOf(*open, Visibility(true)))
            .containsExactly(Cancel(GatewayAlertKind.APPROVAL, approvalKey), KeepAlive(false))
        val again = effectsOf(*open, Visibility(true), Visibility(false))
        assertThat(again.filterIsInstance<Post>().single().alert.actions).isEqualTo(AlertActions.Decide(AnswerTarget(approvalId)))
    }

    @Test
    fun `a prompt that arrives while visible appears once the app is hidden`() {
        assertThat(effectsOf(Hello(doc), Inbound(doc, 1, approval))).isEmpty()
        assertThat(effectsOf(Hello(doc), Inbound(doc, 1, approval), Visibility(false)).filterIsInstance<Post>()).hasSize(1)
    }

    @Test
    fun `tray allow sends the encoded answer and hides the prompt`() {
        val effects = effectsOf(*hidden, Inbound(doc, 1, approval), TrayAnswer(AnswerTarget(approvalId), TrayReply.Decide(Decision.ALLOW)))
        assertThat(effects.filterIsInstance<Answer>().single().via).isEqualTo(AnswerRoute.Page(doc, 1))
        assertThat(effects.filterIsInstance<Post>().single().alert.actions).isNull()
    }

    @Test
    fun `a failed send re-posts the prompt and a successful one forgets it`() {
        val opened = arrayOf(*hidden, Inbound(doc, 1, approval))
        val failed = effectsOf(*opened, SendResult(approvalId, ok = false)).filterIsInstance<Post>().single()
        assertThat(failed.alert.note).isEqualTo(AlertNote.NOT_SENT)
        assertThat(failed.alert.body).isEqualTo(effectsOf(*opened).filterIsInstance<Post>().single().alert.body)
        val (state, effects) = run(*opened, SendResult(approvalId, ok = true))
        assertThat(effects).contains(Cancel(GatewayAlertKind.APPROVAL, approvalKey))
        assertThat(state.prompts).isEmpty()
    }

    @Test
    fun `a prompt already sending is not sent twice`() {
        val target = AnswerTarget(approvalId)
        assertThat(effectsOf(*hidden, Inbound(doc, 1, approval), TrayAnswer(target, TrayReply.Decide(Decision.ALLOW)), TrayAnswer(target, TrayReply.Decide(Decision.DENY))))
            .isEmpty()
    }

    private fun clarifyWith(vararg questions: ClarifyQuestion) =
        GatewayEvent.ClarifyRequested("s1", clarifyId, questions.toList())

    private fun clarifyActions(request: GatewayEvent.ClarifyRequested, settings: WebappBackgroundSettings = WebappBackgroundSettings()) =
        (run(Hello(doc), SettingsChanged(settings), Visibility(false), Inbound(doc, 1, request)).second
            .filterIsInstance<Post>().single()).alert.actions

    @Test
    fun `a one-question clarify offers a button per choice up to three, else a reply`() {
        val target = AnswerTarget(clarifyId)
        assertThat(clarifyActions(clarifyWith(ClarifyQuestion("q1", "Pick", listOf("a", "b", "c")))))
            .isEqualTo(AlertActions.Choose(target, listOf("a", "b", "c")))
        assertThat(clarifyActions(clarifyWith(ClarifyQuestion("q1", "Pick", listOf("a")))))
            .isEqualTo(AlertActions.Choose(target, listOf("a")))
        assertThat(clarifyActions(clarifyWith(ClarifyQuestion("q1", "Pick", listOf("a", "b", "c", "d")))))
            .isEqualTo(AlertActions.Reply(target))
        assertThat(clarifyActions(clarify)).isEqualTo(AlertActions.Reply(target))
    }

    @Test
    fun `multi-question, multi-select, id-less and preview-off clarifies are tap-only`() {
        assertThat(clarifyActions(clarifyWith(ClarifyQuestion("q1", "One"), ClarifyQuestion("q2", "Two")))).isNull()
        assertThat(clarifyActions(clarifyWith(ClarifyQuestion("q1", "Pick", listOf("a", "b"), multiSelect = true)))).isNull()
        assertThat(clarifyActions(clarifyWith(ClarifyQuestion(null, "Which?")))).isNull()
        assertThat(clarifyActions(clarify, WebappBackgroundSettings(showPreview = false))).isNull()
    }

    @Test
    fun `a clarify with many choices lists them under the question`() {
        val request = clarifyWith(ClarifyQuestion("q1", "Pick", listOf("a", "b", "c", "d")))
        val alert = (effectsOf(*hidden, Inbound(doc, 1, request)).single() as Post).alert
        assertThat(alert.body).isEqualTo("Pick\n• a\n• b\n• c\n• d")
        val few = (effectsOf(*hidden, Inbound(doc, 1, clarifyWith(ClarifyQuestion("q1", "Pick", listOf("a"))))).single() as Post)
        assertThat(few.alert.body).isEqualTo("Pick")
    }

    @Test
    fun `a tray choice or reply sends the clarify answer and hides the prompt`() {
        val target = AnswerTarget(clarifyId)
        val choices = clarifyWith(ClarifyQuestion("q1", "Pick", listOf("main", "dev")))
        val result = effectsOf(*hidden, Inbound(doc, 1, choices), TrayAnswer(target, TrayReply.Choose(1)))
        assertThat(result.filterIsInstance<Answer>().single().via).isEqualTo(AnswerRoute.Page(doc, 1))
    }

    @Test
    fun `tray replies that do not match the prompt's actions are dropped`() {
        val target = AnswerTarget(clarifyId)
        val choices = clarifyWith(ClarifyQuestion("q1", "Pick", listOf("main", "dev")))
        val two = clarifyWith(ClarifyQuestion("q1", "One"), ClarifyQuestion("q2", "Two"))
        listOf(
            clarify to TrayReply.Decide(Decision.ALLOW),
            clarify to TrayReply.Choose(0),
            clarify to TrayReply.Reply("   "),
            choices to TrayReply.Reply("main"),
            choices to TrayReply.Choose(2),
            choices to TrayReply.Choose(-1),
            two to TrayReply.Reply("x"),
        ).forEach { (request, reply) ->
            assertWithMessage("$reply").that(effectsOf(*hidden, Inbound(doc, 1, request), TrayAnswer(target, reply))).isEmpty()
        }
        assertThat(
            effectsOf(*hidden, Inbound(doc, 1, approval), TrayAnswer(AnswerTarget(approvalId), TrayReply.Choose(0)))
        ).isEmpty()
    }

    @Test
    fun `the page answering a prompt itself cancels it`() {
        assertThat(effectsOf(*hidden, Inbound(doc, 1, approval), Responded(doc, 1, approvalId)))
            .containsExactly(Cancel(GatewayAlertKind.APPROVAL, approvalKey))
        assertThat(effectsOf(*hidden, Inbound(doc, 1, approval), Responded(doc, 2, approvalId)))
            .containsExactly(Cancel(GatewayAlertKind.APPROVAL, approvalKey))
        assertThat(effectsOf(*hidden, Inbound(doc, 1, approval), Responded(doc, 1, approvalId), Inbound(doc, 1, approval))).isEmpty()
    }

    @Test
    fun `approval cancelled withdraws matching approvals only`() {
        val other = GatewayEvent.ApprovalRequested("s1", RpcId.fromToken("8")!!, "r2", "ls", null, null, ApprovalChoice.entries)
        val otherKey = other.rpcId.json
        val open = arrayOf(*hidden, Inbound(doc, 1, approval), Inbound(doc, 1, other), Inbound(doc, 1, clarify))
        assertThat(effectsOf(*open, Inbound(doc, 1, GatewayEvent.ApprovalCancelled("s1", setOf("r1")))))
            .containsExactly(Cancel(GatewayAlertKind.APPROVAL, approvalKey))
        assertThat(effectsOf(*open, Inbound(doc, 1, GatewayEvent.ApprovalCancelled("s1", emptySet()))))
            .containsExactly(
                Cancel(GatewayAlertKind.APPROVAL, approvalKey),
                Cancel(GatewayAlertKind.APPROVAL, otherKey),
            )
        assertThat(effectsOf(*open, Inbound(doc, 1, GatewayEvent.ApprovalCancelled("s9", emptySet())))).isEmpty()
    }

    @Test
    fun `a closed socket cancels its prompts`() {
        assertThat(effectsOf(*hidden, Inbound(doc, 1, approval), Inbound(doc, 2, clarify), SocketClosed(doc, 1)))
            .containsExactly(Cancel(GatewayAlertKind.APPROVAL, approvalKey))
    }

    @Test
    fun `visible document reload retains session facts and deduplication but server switch clears them`() {
        val info = GatewayEvent.SessionInfo("s1", "stored", true, "Title")
        val done = GatewayEvent.TurnEnded("s1", TurnOutcome.COMPLETE, "Done", null, 12)
        val before = run(Hello(doc), Inbound(doc, 1, info), Inbound(doc, 1, done)).first
        val reloaded = WebappAlertReducer.reduce(before, DocumentGone).first
        assertThat(reloaded.sessions).isEqualTo(before.sessions)
        assertThat(reloaded.seen).isEqualTo(before.seen)
        val changed = WebappAlertReducer.reduce(reloaded, WebappInput.ServerChanged).first
        assertThat(changed.sessions).isEmpty()
        assertThat(changed.seen).isEmpty()
    }

    @Test
    fun `a new document cancels the old prompts and stale answers are dropped`() {
        val docB = DocId("doc-b")
        val open = arrayOf(*hidden, Inbound(doc, 1, approval))
        assertThat(effectsOf(*open, Hello(docB))).containsExactly(Cancel(GatewayAlertKind.APPROVAL, approvalKey))
        assertThat(effectsOf(*open, Hello(docB), TrayAnswer(AnswerTarget(approvalId), TrayReply.Decide(Decision.ALLOW)))).isEmpty()
        assertThat(effectsOf(*open, Hello(docB), Inbound(doc, 1, completed))).isEmpty()
        assertThat(effectsOf(*open, DocumentGone))
            .containsExactly(Cancel(GatewayAlertKind.APPROVAL, approvalKey))
        assertThat(effectsOf(*open, DocumentGone, Inbound(doc, 1, approval))).isEmpty()
    }

    @Test
    fun `disabling a kind cancels its live prompts and enabling restores them`() {
        val off = SettingsChanged(WebappBackgroundSettings(disabled = setOf(GatewayAlertKind.APPROVAL)))
        assertThat(effectsOf(*hidden, Inbound(doc, 1, approval), off))
            .containsExactly(Cancel(GatewayAlertKind.APPROVAL, approvalKey))
        assertThat(effectsOf(*hidden, Inbound(doc, 1, approval), off, SettingsChanged(WebappBackgroundSettings())).single())
            .isInstanceOf(Post::class.java)
    }

    @Test
    fun `an alert tap opens its session once the app is visible`() {
        val tapped = arrayOf(*hidden, FocusRequested("s1"))
        assertThat(effectsOf(*tapped)).isEmpty()
        assertThat(effectsOf(*tapped, Visibility(true))).containsExactly(KeepAlive(false), FocusSession("s1"))
        assertThat(allEffects(*tapped, Visibility(true), Visibility(false), Visibility(true)).filterIsInstance<FocusSession>())
            .containsExactly(FocusSession("s1"))
        assertThat(effectsOf(Hello(doc), FocusRequested("s2"))).containsExactly(FocusSession("s2"))
        assertThat(effectsOf(*hidden, FocusRequested("s1"), FocusRequested("s2"), Visibility(true)))
            .contains(FocusSession("s2"))
    }

    @Test
    fun `a focus request without a live document is dropped`() {
        assertThat(run(*hidden, FocusRequested("s1"), DocumentGone, Visibility(true)).second.filterIsInstance<FocusSession>())
            .isEmpty()
        assertThat(effectsOf(*hidden, FocusRequested("s1"), Hello(DocId("doc-b")), Visibility(true)))
            .doesNotContain(FocusSession("s1"))
        val (state, effects) = run(FocusRequested("s1"))
        assertThat(effects).isEmpty()
        assertThat(state.focus).isNull()
    }

    @Test
    fun `alerts carry their session for the tap`() {
        assertThat((effectsOf(*hidden, Inbound(doc, 1, approval)).single() as Post).alert.sessionId).isEqualTo("s1")
        val background = GatewayEvent.BackgroundCompleted("s2", "Report ready")
        assertThat((effectsOf(*hidden, Inbound(doc, 1, background)).single() as Post).alert.sessionId).isEqualTo("s2")
    }

    @Test
    fun `session titles stay bounded`() {
        val last = WebappState.MAX_SESSIONS + 8
        val inputs = (1..last).map { Inbound(doc, 1, GatewayEvent.SessionTitled("s$it", "t$it")) }
        val state = run(Hello(doc), *inputs.toTypedArray()).first
        assertThat(state.sessions).hasSize(WebappState.MAX_SESSIONS)
        assertThat(state.sessions).containsKey("s$last")
        assertThat(state.sessions).doesNotContainKey("s1")
    }

    @Test
    fun `notification ids stay inside each kind's range`() {
        GatewayAlertKind.entries.forEach { kind ->
            listOf("s1", "1|7", "", "x".repeat(200)).forEach { key ->
                assertThat(kind.notificationId(key) ushr 24).isEqualTo(kind.ordinal + 1)
            }
        }
        assertThat(GatewayAlertKind.entries.map { it.channelId }.toSet()).hasSize(GatewayAlertKind.entries.size)
        assertThat(GatewayAlertKind.entries.map { it.storageKey }.toSet()).hasSize(GatewayAlertKind.entries.size)
    }

    @Test
    fun `disabled kinds round trip through storage and unknown keys are ignored`() {
        val settings = WebappBackgroundSettings(disabled = setOf(GatewayAlertKind.CLARIFY, GatewayAlertKind.TURN_FAILED))
        assertThat(WebappBackgroundSettings.disabledFromStorage(settings.disabledStorageKeys())).isEqualTo(settings.disabled)
        assertThat(WebappBackgroundSettings.disabledFromStorage(setOf("approval", "from_the_future")))
            .containsExactly(GatewayAlertKind.APPROVAL)
        assertThat(WebappBackgroundSettings.disabledFromStorage(null)).isEmpty()
    }
}
