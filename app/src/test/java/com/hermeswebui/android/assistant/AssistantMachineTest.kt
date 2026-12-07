package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.webapp.TicketResult
import com.hermeswebui.android.webapp.TurnOutcome
import org.json.JSONObject
import org.junit.Test

class AssistantMachineTest {
    private var state = AssistantState()
    private val sent = mutableListOf<JSONObject>()
    private val effects = mutableListOf<AssistantEffect>()

    /** The wall clock handed to the machine; tests move it by hand. */
    private var now = 1_700_000_000_000L

    private fun feed(vararg inputs: AssistantInput) {
        inputs.forEach { input ->
            val (next, out) = AssistantMachine.reduce(state, input, now)
            state = next
            effects += out
            out.filterIsInstance<AssistantEffect.Send>().forEach { sent += JSONObject(it.frame) }
        }
    }

    private fun gen() = state.gen
    private fun frame(frame: AssistantFrame) = AssistantInput.Received(gen(), frame)
    private fun lastCall(method: String) = sent.last { it.optString("method") == method }
    private fun reply(method: String, result: AssistantFrame.Reply.() -> AssistantFrame.Reply = { this }) =
        frame(AssistantFrame.Reply(lastCall(method).getInt("id")).result())

    /** Panel shown, socket ready on a server of the given contract. */
    private fun connect(authority: Boolean = true) {
        feed(AssistantInput.Shown(true))
        feed(AssistantInput.Ticket(gen(), TicketResult("t")))
        feed(AssistantInput.Opened(gen()))
        feed(frame(AssistantFrame.Ready(authority)))
    }

    /** The retry fires and a new socket comes up; each step reads the generation the previous one made. */
    private fun reconnect(authority: Boolean) {
        feed(AssistantInput.RetryDue(gen()))
        feed(AssistantInput.Ticket(gen(), TicketResult("t")))
        feed(AssistantInput.Opened(gen()))
        feed(frame(AssistantFrame.Ready(authority)))
    }

    private fun ask(text: String = "hello", id: String = "turn-1") =
        feed(AssistantInput.Ask(id, AssistantMode.ASK, text, text))

    private fun created() = feed(reply("session.create") { copy(sessionId = "live-1", storedId = "stored-1") })

    @Test
    fun `SOUL dot md is read from the profile and never written from the app`() {
        connect()
        feed(AssistantInput.RefreshSoul("nova"))

        val params = lastCall("profiles.describe").getJSONObject("params")
        assertThat(params.getString("name")).isEqualTo("nova")

        feed(reply("profiles.describe") { copy(soul = "내 이름은 winter. 반말로 다정하게.") })
        assertThat(state.souls["nova"]).isEqualTo("내 이름은 winter. 반말로 다정하게.")

        // 앱은 SOUL.md를 쓰지 않는다: 저장 경로(profiles.configure)가 한 번도 나가면 안 된다.
        assertThat(sent.map { it.getString("method") }).doesNotContain("profiles.configure")
    }

    @Test
    fun `a call's lines show up in the chat as they are spoken, then give way to one record`() {
        connect()
        feed(AssistantInput.VoiceEcho("echo-1", me = true, text = "서버 디스크 얼마나 남았어?"))
        feed(AssistantInput.VoiceEcho("echo-2", me = false, text = "132GB 남았어."))

        // Mine is a question bubble, the bot's is an answer bubble: the conversation reads like a chat.
        assertThat(state.turns.map { it.question }).containsExactly("서버 디스크 얼마나 남았어?", "").inOrder()
        assertThat(state.turns.last().final).isEqualTo("132GB 남았어.")

        feed(AssistantInput.ClearVoiceEcho(listOf("echo-1", "echo-2")))
        ask("나: 서버 디스크 얼마나 남았어?\nNova: 132GB 남았어.", id = "record-1")
        // The preview is gone; the call is one submitted turn, which is what the server keeps.
        assertThat(state.turns.map { it.id }).containsExactly("record-1")
    }

    @Test
    fun `a finished voice call is submitted as a real turn, so it becomes a session`() {
        connect()
        val record = "🎙 음성 통화 02:11 · Nova\n나: 안녕\nNova: 응, 안녕"
        // The regression: this used to be a local-only note, so it never reached the server and the call
        // was absent from every session list once the screen was refreshed.
        feed(AssistantInput.Ask("voice-call-1", AssistantMode.ASK, record, record,
            surface = com.hermeswebui.android.assistant.voice.HermesHandOff.SURFACE))

        assertThat(state.turns.single().question).isEqualTo(record)
        assertThat(lastCall("session.create")).isNotNull()
        created()
        val submit = lastCall("prompt.submit").getJSONObject("params")
        assertThat(submit.getString("text")).isEqualTo(record)
        assertThat(submit.getString("surface")).isEqualTo("voice-live")
    }

    @Test
    fun `a question creates the chat, is submitted with its own id and streams to a final answer`() {
        connect()
        assertThat(sent.map { it.getString("method") }).containsExactly("client.capabilities")
        ask()
        assertThat(lastCall("session.create").getJSONObject("params").has("request_id")).isTrue()
        created()
        val submit = lastCall("prompt.submit").getJSONObject("params")
        assertThat(submit.getString("session_id")).isEqualTo("live-1")
        assertThat(submit.getString("submission_id")).isEqualTo("turn-1")
        feed(reply("prompt.submit"))
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.ACCEPTED)

        feed(
            frame(AssistantFrame.Delta("live-1", "Hel", segment = 0, offset = 0)),
            frame(AssistantFrame.Delta("live-1", "Hel", segment = 0, offset = 0)),
            frame(AssistantFrame.Delta("live-1", "lo", segment = 0, offset = 3)),
            frame(AssistantFrame.Delta("other-chat", "noise", segment = 0, offset = 0)),
        )
        assertThat(state.turns.single().answer).isEqualTo("Hello")
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.STREAMING)
        feed(frame(AssistantFrame.Completed("live-1", TurnOutcome.COMPLETE, "Hello there", null)))
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.DONE)
        assertThat(state.turns.single().answer).isEqualTo("Hello there")
    }

    @Test
    fun `one question runs at a time and the next waits for the first to finish`() {
        connect()
        ask("one", "a")
        created()
        ask("two", "b")
        assertThat(sent.count { it.optString("method") == "prompt.submit" }).isEqualTo(1)
        assertThat(state.turns.last().status).isEqualTo(TurnStatus.QUEUED)
        feed(frame(AssistantFrame.Completed("live-1", TurnOutcome.COMPLETE, "done", null)))
        assertThat(lastCall("prompt.submit").getJSONObject("params").getString("submission_id")).isEqualTo("b")
    }

    @Test
    fun `a standard gateway sends idempotency_key and omits submission_id while canonical falls back on 4000`() {
        connect(authority = false)
        ask()
        val createParams = lastCall("session.create").getJSONObject("params")
        assertThat(createParams.has("request_id")).isFalse()
        assertThat(createParams.has("idempotency_key")).isTrue()
        created()
        assertThat(lastCall("prompt.submit").getJSONObject("params").has("submission_id")).isFalse()
        feed(reply("prompt.submit") { copy(errorCode = 4000, errorMessage = "invalid params") })
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.FAILED)

        state = AssistantState()
        sent.clear()
        effects.clear()
        connect(authority = true)
        ask()
        created()
        assertThat(lastCall("prompt.submit").getJSONObject("params").has("submission_id")).isTrue()
        feed(reply("prompt.submit") { copy(errorCode = 4000, errorMessage = "invalid params") })
        assertThat(lastCall("prompt.submit").getJSONObject("params").has("submission_id")).isFalse()
        feed(reply("prompt.submit") { copy(errorCode = 4000, errorMessage = "invalid params") })
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.FAILED)
    }

    @Test
    fun `a question whose receipt was lost is resent with the same id only on a canonical server`() {
        connect(authority = true)
        ask()
        created()
        feed(AssistantInput.Closed(gen()))
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.UNKNOWN)
        reconnect(true)
        assertThat(lastCall("session.resume").getJSONObject("params").getString("session_id")).isEqualTo("stored-1")
        feed(reply("session.resume") { copy(sessionId = "live-2", storedId = "stored-1", running = false) })
        val resent = lastCall("prompt.submit").getJSONObject("params")
        assertThat(resent.getString("submission_id")).isEqualTo("turn-1")
        assertThat(resent.getString("session_id")).isEqualTo("live-2")
    }

    @Test
    fun `on a legacy server a lost receipt is settled from the transcript, never by resending`() {
        connect(authority = false)
        ask("what time is it")
        created()
        feed(AssistantInput.Closed(gen()))
        reconnect(false)
        val submits = sent.count { it.optString("method") == "prompt.submit" }
        feed(reply("session.resume") {
            copy(sessionId = "live-2", running = false, lastQuestion = "what time is it", lastAnswer = "Noon")
        })
        assertThat(sent.count { it.optString("method") == "prompt.submit" }).isEqualTo(submits)
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.DONE)
        assertThat(state.turns.single().answer).isEqualTo("Noon")
    }

    @Test
    fun `lost resume reply is retried after reconnect before queued question is sent`() {
        connect()
        feed(AssistantInput.OpenChat("stored-retry", "chat"))
        val oldGen = gen()
        val oldResumeId = lastCall("session.resume").getInt("id")
        ask("hello")
        assertThat(sent.count { it.optString("method") == "prompt.submit" }).isEqualTo(0)

        feed(AssistantInput.Closed(oldGen))
        reconnect(true)
        val resumes = sent.filter { it.optString("method") == "session.resume" }
        assertThat(resumes).hasSize(2)
        assertThat(resumes.last().getJSONObject("params").getString("session_id")).isEqualTo("stored-retry")
        feed(AssistantInput.Received(oldGen, AssistantFrame.Reply(oldResumeId, sessionId = "stale")))
        assertThat(state.runtimeId).isNull()
        assertThat(sent.count { it.optString("method") == "prompt.submit" }).isEqualTo(0)

        feed(reply("session.resume") { copy(sessionId = "live-retry", storedId = "stored-retry") })
        assertThat(state.runtimeId).isEqualTo("live-retry")
        assertThat(sent.count { it.optString("method") == "prompt.submit" }).isEqualTo(1)
        assertThat(lastCall("prompt.submit").getJSONObject("params").getString("session_id")).isEqualTo("live-retry")
    }

    @Test
    fun `hiding during connection closes an unwanted attempt and ignores stale callbacks`() {
        feed(AssistantInput.Shown(true))
        val oldGen = gen()
        feed(AssistantInput.Ticket(oldGen, TicketResult("t")))
        assertThat(state.link).isInstanceOf(AssistantLink.Connecting::class.java)
        feed(AssistantInput.Shown(false))
        assertThat(state.link).isEqualTo(AssistantLink.Idle)
        assertThat(effects.filterIsInstance<AssistantEffect.Close>().last().gen).isEqualTo(oldGen)
        feed(AssistantInput.Opened(oldGen), AssistantInput.Received(oldGen, AssistantFrame.Ready(true)))
        assertThat(state.link).isEqualTo(AssistantLink.Idle)
        assertThat(sent).isEmpty()
        feed(AssistantInput.Shown(true))
        assertThat(state.gen).isGreaterThan(oldGen)
        assertThat(state.link).isInstanceOf(AssistantLink.Minting::class.java)
    }

    @Test
    fun `hiding while opening a chat keeps its connecting attempt wanted`() {
        feed(AssistantInput.Shown(true), AssistantInput.OpenChat("stored-opening", "chat"))
        val currentGen = gen()
        feed(AssistantInput.Ticket(currentGen, TicketResult("t")), AssistantInput.Shown(false))
        assertThat(state.link).isInstanceOf(AssistantLink.Connecting::class.java)
        assertThat(effects.filterIsInstance<AssistantEffect.Close>()).isEmpty()
        feed(AssistantInput.Opened(currentGen), frame(AssistantFrame.Ready(true)))
        assertThat(sent.count { it.optString("method") == "session.resume" }).isEqualTo(1)
    }

    @Test
    fun `closing the panel keeps the socket for a running answer, then lingers before closing`() {
        connect()
        ask()
        created()
        feed(AssistantInput.Shown(false))
        assertThat(effects.filterIsInstance<AssistantEffect.Close>()).isEmpty()
        feed(frame(AssistantFrame.Completed("live-1", TurnOutcome.COMPLETE, "ok", null)))
        val linger = effects.filterIsInstance<AssistantEffect.LingerAfter>().single()
        assertThat(state.link).isEqualTo(AssistantLink.Ready)
        feed(AssistantInput.LingerDue(linger.token))
        assertThat(state.link).isEqualTo(AssistantLink.Idle)
        assertThat(effects.last()).isInstanceOf(AssistantEffect.Close::class.java)
    }

    @Test
    fun `reopening during the linger reuses the socket and a stale timer cannot close it`() {
        connect()
        feed(AssistantInput.Shown(false))
        val linger = effects.filterIsInstance<AssistantEffect.LingerAfter>().single()
        val mints = effects.count { it is AssistantEffect.Mint }
        feed(AssistantInput.Shown(true))
        assertThat(effects.count { it is AssistantEffect.Mint }).isEqualTo(mints)
        feed(AssistantInput.LingerDue(linger.token))
        assertThat(state.link).isEqualTo(AssistantLink.Ready)
        assertThat(effects.none { it is AssistantEffect.Close }).isTrue()
    }

    @Test
    fun `a refused sign-in waits for the panel to open again`() {
        feed(AssistantInput.Shown(true))
        feed(AssistantInput.Ticket(gen(), TicketResult(null, signedOut = true)))
        assertThat(state.link).isEqualTo(AssistantLink.SignedOut)
        feed(AssistantInput.Shown(false), AssistantInput.Shown(true))
        assertThat(state.link).isInstanceOf(AssistantLink.Minting::class.java)
    }

    @Test
    fun `stop interrupts the running turn and drops queued ones`() {
        connect()
        ask("one", "a")
        created()
        ask("two", "b")
        feed(AssistantInput.Stop)
        assertThat(lastCall("session.interrupt").getJSONObject("params").getString("session_id")).isEqualTo("live-1")
        assertThat(state.turns.last().status).isEqualTo(TurnStatus.STOPPED)
    }

    private fun attachIds() = effects.filterIsInstance<AssistantEffect.Attach>()

    @Test
    fun `photos are uploaded to the new chat first and named in the question on a canonical server`() {
        connect()
        feed(AssistantInput.Ask("turn-1", AssistantMode.ASK, "what flower", "what flower", images = listOf("p1", "p2")))
        created()
        assertThat(attachIds().map { it.imageId to it.sessionId }).containsExactly("p1" to "live-1", "p2" to "live-1")
        assertThat(sent.none { it.optString("method") == "prompt.submit" }).isTrue()
        val (first, second) = attachIds()
        feed(frame(AssistantFrame.Reply(first.id, attached = true, path = "/up/p1.jpg", mime = "image/jpeg")))
        assertThat(sent.none { it.optString("method") == "prompt.submit" }).isTrue()
        feed(frame(AssistantFrame.Reply(second.id, attached = true, path = "/up/p2.jpg", mime = "image/jpeg")))
        val attachments = lastCall("prompt.submit").getJSONObject("params").getJSONArray("attachments")
        assertThat((0 until attachments.length()).map { attachments.getJSONObject(it).getString("path") })
            .containsExactly("/up/p1.jpg", "/up/p2.jpg").inOrder()
    }

    @Test
    fun `a legacy server keeps uploaded photos on the session, so the question names none`() {
        connect(authority = false)
        feed(AssistantInput.Ask("turn-1", AssistantMode.ASK, "", "describe", images = listOf("p1")))
        created()
        feed(frame(AssistantFrame.Reply(attachIds().single().id, attached = true, path = "/tmp/p1.jpg")))
        assertThat(lastCall("prompt.submit").getJSONObject("params").has("attachments")).isFalse()
    }

    @Test
    fun `a refused photo fails the question instead of sending it without the photo`() {
        connect()
        feed(AssistantInput.Ask("turn-1", AssistantMode.ASK, "what", "what", images = listOf("p1")))
        created()
        feed(frame(AssistantFrame.Reply(attachIds().single().id, attached = false, errorMessage = "too large")))
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.FAILED)
        assertThat(sent.none { it.optString("method") == "prompt.submit" }).isTrue()
    }

    @Test
    fun `asking a failed question again replaces it with a fresh turn`() {
        connect()
        ask("hello", "a")
        created()
        feed(reply("prompt.submit") { copy(errorCode = 5000, errorMessage = "boom") })
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.FAILED)
        feed(AssistantInput.Again("a", "b"))
        assertThat(state.turns.map { it.id }).containsExactly("b")
        assertThat(lastCall("prompt.submit").getJSONObject("params").getString("submission_id")).isEqualTo("b")
        // A turn that is still running cannot be asked again.
        feed(AssistantInput.Again("b", "c"))
        assertThat(state.turns.map { it.id }).containsExactly("b")
    }

    @Test
    fun `a chunk sent again is not appended twice`() {
        val first = AssistantMachine.appendChunk(emptyMap(), AssistantFrame.Delta("s", "abc", 0, 0))
        val overlap = AssistantMachine.appendChunk(first, AssistantFrame.Delta("s", "bcd", 0, 1))
        assertThat(overlap[0]).isEqualTo("abcd")
        val next = AssistantMachine.appendChunk(overlap, AssistantFrame.Delta("s", "x", 1, 0))
        assertThat(next).containsExactly(0, "abcd", 1, "x")
    }

    @Test
    fun `a delta the stream skipped does not hold every chunk after it`() {
        connect()
        ask("상태 알려줘", "a")
        created()
        feed(frame(AssistantFrame.Started("live-1")))
        feed(frame(AssistantFrame.Delta("live-1", "안녕하", 0, 0)))
        // The chunk that continued at offset 3 never arrived; the ones after it are already past the gap.
        feed(frame(AssistantFrame.Delta("live-1", "하세요", 0, 9)))
        assertThat(state.turns.single().answer).isEqualTo("안녕하")
        feed(frame(AssistantFrame.Delta("live-1", ". 확인할게요", 0, 12)))
        // A second chunk overtook the held one: the gap cannot be filled, so the text is joined on.
        assertThat(state.turns.single().pendingChunks).isEmpty()
        assertThat(state.turns.single().answer).startsWith("안녕하")
        assertThat(state.turns.single().answer).contains("하세요")
    }

    @Test
    fun `a completed turn releases a chunk its stream never filled`() {
        connect()
        ask("상태 알려줘", "a")
        created()
        feed(frame(AssistantFrame.Started("live-1")))
        feed(frame(AssistantFrame.Delta("live-1", "안녕하", 0, 0)))
        feed(frame(AssistantFrame.Delta("live-1", "하세요", 0, 8)))
        assertThat(state.turns.single().answer).isEqualTo("안녕하")
        // The server ends the turn without repeating the text: what was held is still the answer's tail.
        feed(frame(AssistantFrame.Completed("live-1", TurnOutcome.COMPLETE, null, null)))
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.DONE)
        assertThat(state.turns.single().answer).contains("하세요")
        assertThat(state.turns.single().pendingChunks).isEmpty()
    }

    @Test
    fun `a dropped socket stops holding chunks the next stream will never fill`() {
        connect()
        ask("상태 알려줘", "a")
        created()
        feed(frame(AssistantFrame.Started("live-1")))
        feed(frame(AssistantFrame.Delta("live-1", "안녕하", 0, 0)))
        feed(frame(AssistantFrame.Delta("live-1", "하세요", 0, 8)))
        assertThat(state.turns.single().pendingChunks).isNotEmpty()
        // The stream that owned the gap is gone; the buffer must not survive into the next one.
        feed(AssistantInput.Closed(gen()))
        assertThat(state.turns.single().pendingChunks).isEmpty()
        assertThat(state.turns.single().answer).isEqualTo("안녕하")
    }

    @Test
    fun `the bots are read once the socket is up, each with its picture, and a chat of another bot names its profile`() {
        feed(AssistantInput.RefreshProfiles)
        assertThat(state.wanted).isTrue()
        feed(AssistantInput.Ticket(gen(), TicketResult("t")), AssistantInput.Opened(gen()))
        feed(frame(AssistantFrame.Ready(true)))
        val rows = listOf(ProfileRow("default", "Hermes", own = true), ProfileRow("patch-pilot", "Pilot", hasAvatar = false))
        feed(reply("profiles.list") { copy(profiles = rows) })
        assertThat(state.profiles).isEqualTo(rows)
        val asked = sent.filter { it.optString("method") == "profiles.get_asset" }
        assertThat(asked.map { it.getJSONObject("params").getString("name") }).containsExactly("default")
        feed(frame(AssistantFrame.Reply(asked.single().getInt("id"), asset = "data:image/png;base64,AAAA")))
        assertThat(effects).contains(AssistantEffect.Avatar("default", "data:image/png;base64,AAAA"))

        feed(AssistantInput.Shown(true), AssistantInput.OpenChat("s-1", "Fix", profile = "patch-pilot"))
        assertThat(lastCall("session.resume").getJSONObject("params").getString("profile")).isEqualTo("patch-pilot")
        assertThat(state.bot).isEqualTo(rows[1])
        feed(reply("session.resume") { copy(sessionId = "live-1", storedId = "s-1b", history = emptyList()) })
        ask("go")
        assertThat(lastCall("prompt.submit").getJSONObject("params").getString("profile")).isEqualTo("patch-pilot")
        // The same list row again is the chat already open, whatever durable id the server answered with.
        val resumes = sent.count { it.optString("method") == "session.resume" }
        feed(frame(AssistantFrame.Completed("live-1", TurnOutcome.COMPLETE, "done", null)))
        feed(AssistantInput.OpenChat("s-1", "Fix", profile = "patch-pilot"))
        assertThat(sent.count { it.optString("method") == "session.resume" }).isEqualTo(resumes)
        assertThat(state.turns).hasSize(1)

        feed(AssistantInput.SelectProfile(null))
        assertThat(state.profile).isNull()
        assertThat(state.turns).isEmpty()
        ask("hello", id = "turn-2")
        assertThat(lastCall("session.create").getJSONObject("params").has("profile")).isFalse()
    }

    @Test
    fun `opening an earlier chat attaches to it and shows its transcript, then a question goes to that chat`() {
        connect()
        feed(AssistantInput.OpenChat("stored-9", "Old chat"))
        assertThat(state.opening).isTrue()
        assertThat(lastCall("session.resume").getJSONObject("params").getString("session_id")).isEqualTo("stored-9")
        val history = listOf(HistoryRow(HistoryRole.USER, "q"), HistoryRow(HistoryRole.ASSISTANT, "a"))
        feed(reply("session.resume") { copy(sessionId = "live-9", storedId = "stored-9", history = history) })
        assertThat(state.opening).isFalse()
        assertThat(state.history).isEqualTo(history)
        assertThat(state.turns).isEmpty()
        assertThat(state.title).isEqualTo("Old chat")

        ask("more")
        assertThat(sent.none { it.optString("method") == "session.create" }).isTrue()
        assertThat(lastCall("prompt.submit").getJSONObject("params").getString("session_id")).isEqualTo("live-9")
        // A reconnect resumes the same chat; its transcript now repeats this screen's turn and is not taken again.
        feed(AssistantInput.Closed(gen()))
        reconnect(true)
        feed(reply("session.resume") { copy(sessionId = "live-10", storedId = "stored-9", history = history + HistoryRow(HistoryRole.USER, "more")) })
        assertThat(state.history).isEqualTo(history)

        // A running turn keeps its chat.
        feed(AssistantInput.OpenChat("stored-2", null))
        assertThat(state.storedId).isEqualTo("stored-9")
    }

    @Test
    fun `a turn records when it was sent and when its answer settled`() {
        connect()
        now = 1_700_000_100_000L
        ask("hello")
        // It waits in line, unsent, so it has no send time yet.
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.QUEUED)
        assertThat(state.turns.single().askedAt).isNull()

        now = 1_700_000_101_000L
        created()
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.SENDING)
        assertThat(state.turns.single().askedAt).isEqualTo(1_700_000_101_000L)
        assertThat(state.turns.single().answeredAt).isNull()

        now = 1_700_000_104_000L
        feed(frame(AssistantFrame.Delta("live-1", "part", 0, 0)))
        assertThat(state.turns.single().answeredAt).isNull()

        now = 1_700_000_120_000L
        feed(frame(AssistantFrame.Completed("live-1", TurnOutcome.COMPLETE, "done", null)))
        assertThat(state.turns.single().askedAt).isEqualTo(1_700_000_101_000L)
        assertThat(state.turns.single().answeredAt).isEqualTo(1_700_000_120_000L)

        // A later input never moves a settled bubble's time.
        now = 1_700_000_900_000L
        feed(AssistantInput.Shown(true))
        assertThat(state.turns.single().answeredAt).isEqualTo(1_700_000_120_000L)
    }

    @Test
    fun `a failed or interrupted answer also records its completion time`() {
        connect()
        now = 1_700_000_200_000L
        ask("hello")
        created()
        now = 1_700_000_205_000L
        feed(frame(AssistantFrame.Completed("live-1", TurnOutcome.ERROR, null, "boom")))
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.FAILED)
        assertThat(state.turns.single().answeredAt).isEqualTo(1_700_000_205_000L)

        now = 1_700_000_300_000L
        ask("again", id = "turn-2")
        assertThat(lastCall("prompt.submit").getJSONObject("params").getString("submission_id")).isEqualTo("turn-2")
        now = 1_700_000_310_000L
        feed(frame(AssistantFrame.Completed("live-1", TurnOutcome.INTERRUPTED, "cut", null)))
        val stopped = state.turns.last()
        assertThat(stopped.status).isEqualTo(TurnStatus.STOPPED)
        assertThat(stopped.answeredAt).isEqualTo(1_700_000_310_000L)
    }

    @Test
    fun `an opened chat keeps the server's times on its transcript and times only its own question`() {
        connect()
        now = 1_700_000_300_000L
        feed(AssistantInput.OpenChat("stored-9", null))
        val history = listOf(HistoryRow(HistoryRole.USER, "q", 1_700_000_000_250L), HistoryRow(HistoryRole.ASSISTANT, "a", 1_700_000_004_000L))
        feed(reply("session.resume") { copy(sessionId = "live-9", storedId = "stored-9", history = history) })
        assertThat(state.history).isEqualTo(history)
        assertThat(state.turns).isEmpty()

        ask("more")
        assertThat(state.turns.single().askedAt).isEqualTo(1_700_000_300_000L)
    }

    @Test
    fun `the chats screen can leave a chat whose answer is being written`() {
        connect()
        feed(AssistantInput.OpenChat("stored-9", null))
        feed(reply("session.resume") { copy(sessionId = "live-9", storedId = "stored-9", history = emptyList()) })
        ask("again")
        feed(reply("prompt.submit"))
        assertThat(state.busy).isTrue()
        feed(AssistantInput.OpenChat("stored-2", null))
        assertThat(state.storedId).isEqualTo("stored-9")
        feed(AssistantInput.OpenChat("stored-2", null, leave = true))
        assertThat(state.storedId).isEqualTo("stored-2")
        assertThat(state.turns).isEmpty()
        // The answer is not stopped; it goes on at the server and no longer writes into this chat.
        assertThat(sent.none { it.optString("method") == "session.interrupt" }).isTrue()
        feed(frame(AssistantFrame.Delta("live-9", "late", 0, 0)))
        assertThat(state.turns).isEmpty()
    }

    @Test
    fun `a question not sent yet never keeps its chat from opening another`() {
        // The owner's rule: every chat is reachable whatever is in flight. Leaving drops the unsent turn
        // from this screen; `unsentQuestions` is what the screen hands back to the field so none is lost.
        feed(AssistantInput.Shown(true))
        ask("first")
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.QUEUED)
        assertThat(state.unsentQuestions).containsExactly("first")

        feed(AssistantInput.OpenChat("stored-2", null, leave = true))
        assertThat(state.storedId).isEqualTo("stored-2")
        assertThat(state.turns).isEmpty()
    }

    @Test
    fun `a question that may not have arrived never keeps another chat from opening`() {
        val sending = AssistantState(turns = listOf(AssistantTurn("t", AssistantMode.ASK, "q", "q", status = TurnStatus.SENDING)))
        val (next, _) = AssistantMachine.reduce(sending, AssistantInput.OpenChat("stored-2", null, leave = true))
        assertThat(next.storedId).isEqualTo("stored-2")
        // Only a question that never left the phone comes back to the field.
        assertThat(sending.unsentQuestions).isEmpty()
        assertThat(next.unsentQuestions).isEmpty()
    }

    @Test
    fun `every question not sent yet is handed back, not only the last`() {
        feed(AssistantInput.Shown(true))
        ask("first", id = "turn-1")
        ask("second", id = "turn-2")
        assertThat(state.unsentQuestions).containsExactly("first", "second").inOrder()

        feed(AssistantInput.OpenChat("stored-2", null, leave = true))
        assertThat(state.storedId).isEqualTo("stored-2")
        assertThat(state.unsentQuestions).isEmpty()
    }

    @Test
    fun `a question not sent yet can be stopped from the composer`() {
        // The composer shows the same stop for a queued question: it is in flight, and it can be given up.
        feed(AssistantInput.Shown(true))
        ask("first")
        assertThat(state.busy).isTrue()

        feed(AssistantInput.Stop)
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.STOPPED)
        assertThat(state.busy).isFalse()
        assertThat(state.unsentQuestions).isEmpty()
    }

    @Test
    fun `a turn this screen did not send is followed in the opened chat`() {
        connect()
        feed(AssistantInput.OpenChat("stored-9", null))
        feed(reply("session.resume") { copy(sessionId = "live-9", storedId = "stored-9", running = true, history = listOf(HistoryRow(HistoryRole.USER, "q"))) })
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.STREAMING)
        assertThat(state.turns.single().question).isEmpty()
        feed(frame(AssistantFrame.Delta("live-9", "partial", 0, 0)))
        feed(frame(AssistantFrame.Completed("live-9", TurnOutcome.COMPLETE, "whole", null)))
        assertThat(state.turns.single().answer).isEqualTo("whole")

        feed(frame(AssistantFrame.Started("live-9")))
        assertThat(state.turns).hasSize(2)
        feed(frame(AssistantFrame.Started("other")))
        assertThat(state.turns).hasSize(2)
    }

    @Test
    fun `a new chat leaves the opened one`() {
        connect()
        feed(AssistantInput.OpenChat("stored-9", "Old"))
        feed(reply("session.resume") { copy(sessionId = "live-9", storedId = "stored-9", history = listOf(HistoryRow(HistoryRole.USER, "q"))) })
        feed(AssistantInput.NewChat)
        assertThat(state.history).isEmpty()
        assertThat(state.storedId).isNull()
        assertThat(state.title).isNull()
    }

    @Test
    fun `a skill command is resolved by the server and its message is sent as the prompt`() {
        connect()
        feed(AssistantInput.Ask("t1", AssistantMode.ASK, "/summarize the notes", "/summarize the notes"))
        created()
        val dispatch = lastCall("command.dispatch").getJSONObject("params")
        assertThat(dispatch.getString("name")).isEqualTo("summarize")
        assertThat(dispatch.getString("arg")).isEqualTo("the notes")
        assertThat(sent.none { it.optString("method") == "prompt.submit" }).isTrue()
        feed(reply("command.dispatch") { copy(result = org.json.JSONObject("""{"type":"skill","message":"Skill body: the notes"}""")) })
        assertThat(lastCall("prompt.submit").getJSONObject("params").getString("text")).isEqualTo("Skill body: the notes")
        // The bubble keeps what was typed.
        assertThat(state.turns.single().question).isEqualTo("/summarize the notes")
    }

    @Test
    fun `a built-in the dispatcher leaves alone runs through slash exec and shows its output`() {
        connect()
        feed(AssistantInput.Ask("t1", AssistantMode.ASK, "/help", "/help"))
        created()
        feed(reply("command.dispatch") { copy(errorCode = AssistantProtocol.NOT_DISPATCHABLE, errorMessage = "not a quick/plugin/bundle/skill command") })
        assertThat(lastCall("slash.exec").getJSONObject("params").getString("command")).isEqualTo("/help")
        feed(reply("slash.exec") { copy(result = org.json.JSONObject("""{"output":"Commands: ..."}""")) })
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.DONE)
        assertThat(state.turns.single().answer).isEqualTo("Commands: ...")
    }

    @Test
    fun `the slash menu is read once per bot`() {
        connect()
        feed(AssistantInput.LoadSlash)
        assertThat(sent.count { it.optString("method") == "commands.catalog" }).isEqualTo(1)
        feed(AssistantInput.LoadSlash)
        assertThat(sent.count { it.optString("method") == "commands.catalog" }).isEqualTo(1)
        feed(reply("commands.catalog") { copy(result = org.json.JSONObject("""{"pairs":[["/help","Show help"],["/notes","Take notes"],["/draw","Draw"]],
            "skills":{"/notes":{"usage":3},"/draw":{"usage":0}},"categories":[{"name":"Info","pairs":[["/help","Show help"]]},
            {"name":"Session","pairs":[["/clear","Clear"]]},{"name":"Plugin commands","pairs":[["/zap","Zap"]]}]}""")) })
        // By kind (skills, plugins, built-ins), each in alphabetical order.
        assertThat(state.slash.items?.map { it.name }).containsExactly("/draw", "/notes", "/zap", "/clear", "/help").inOrder()
        assertThat(state.slash.items?.map { it.group }?.distinct()).containsExactly("스킬", "플러그인", "기본 명령").inOrder()
        feed(AssistantInput.LoadSlash)
        assertThat(sent.count { it.optString("method") == "commands.catalog" }).isEqualTo(1)
    }

    @Test
    fun `typed text filters the slash rows and keeps their order`() {
        val items = listOf(SlashItem("/help", "Show help", "Info"), SlashItem("/whelp", "x", "Info"), SlashItem("/notes", "help with notes", "스킬"))
        assertThat(AssistantProtocol.filterSlash(items, "/he").map { it.name }).containsExactly("/help", "/whelp", "/notes").inOrder()
        assertThat(AssistantProtocol.filterSlash(items, "/not").map { it.name }).containsExactly("/notes")
        assertThat(AssistantProtocol.filterSlash(items, "/").map { it.name }).containsExactly("/help", "/whelp", "/notes").inOrder()
        assertThat(slashQuery("/he")).isEqualTo("/he")
        assertThat(slashQuery("/help me")).isNull()
        assertThat(SlashCommand.parse("/notes a b")).isEqualTo(SlashCommand("notes", "a b"))
        assertThat(SlashCommand.parse("not a command")).isNull()
        assertThat(SlashCommand.parse("/ path")).isNull()
    }

    @Test
    fun `another chat ending does not clear the approval waiting in this one`() {
        connect()
        ask("q")
        created()
        feed(reply("prompt.submit"))
        val approval = com.hermeswebui.android.webapp.GatewayEvent.ApprovalRequested("live-1", com.hermeswebui.android.webapp.RpcId.of(77)!!,
            "r1", "rm -rf tmp", null, null, listOf(com.hermeswebui.android.webapp.ApprovalChoice.ONCE, com.hermeswebui.android.webapp.ApprovalChoice.DENY))
        feed(frame(AssistantFrame.Request(approval)))
        feed(frame(AssistantFrame.Completed("left-chat", TurnOutcome.COMPLETE, "other", null)))
        assertThat(state.requests).hasSize(1)
        feed(frame(AssistantFrame.Completed("live-1", TurnOutcome.COMPLETE, "done", null)))
        assertThat(state.requests).isEmpty()
    }

    @Test
    fun `a question typed while a chat opens keeps the chat's earlier messages`() {
        connect()
        feed(AssistantInput.OpenChat("stored-9", null))
        ask("new question")
        val history = listOf(HistoryRow(HistoryRole.USER, "old q"), HistoryRow(HistoryRole.ASSISTANT, "old a"))
        feed(reply("session.resume") { copy(sessionId = "live-9", storedId = "stored-9", history = history) })
        assertThat(state.history).isEqualTo(history)
        assertThat(lastCall("prompt.submit").getJSONObject("params").getString("text")).isEqualTo("new question")
    }

    @Test
    fun `a question the transcript never received stops holding the chat`() {
        connect(authority = false)
        ask("lost")
        created()
        feed(AssistantInput.Closed(gen()))
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.UNKNOWN)
        reconnect(false)
        feed(reply("session.resume") { copy(sessionId = "live-2", storedId = "stored-1", running = false, lastQuestion = "something else", lastAnswer = "x") })
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.FAILED)
        assertThat(state.busy).isFalse()
    }

    @Test
    fun `asking a failed command again resolves it as a command`() {
        connect()
        feed(AssistantInput.Ask("t1", AssistantMode.ASK, "/notes x", "/notes x"))
        created()
        feed(reply("command.dispatch") { copy(errorCode = 5000, errorMessage = "boom") })
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.FAILED)
        feed(AssistantInput.Again("t1", "t2"))
        assertThat(lastCall("command.dispatch").getJSONObject("params").getString("name")).isEqualTo("notes")
        assertThat(sent.none { it.optString("method") == "prompt.submit" }).isTrue()
    }

    @Test
    fun `a failed slash list read can be read again`() {
        connect()
        feed(AssistantInput.LoadSlash)
        feed(reply("commands.catalog") { copy(errorCode = 5020, errorMessage = "busy") })
        assertThat(state.slash.items).isNull()
        assertThat(state.slash.failed).isTrue()
        feed(AssistantInput.LoadSlash)
        assertThat(sent.count { it.optString("method") == "commands.catalog" }).isEqualTo(2)
    }

    @Test
    fun `transient session resume error preserves storedId while not-found clears it`() {
        connect()
        ask("hello")
        created()
        feed(AssistantInput.Closed(gen()))
        reconnect(true)
        feed(reply("session.resume") { copy(errorCode = 5000, errorMessage = "temporary failure") })
        assertThat(state.storedId).isEqualTo("stored-1")

        feed(AssistantInput.Closed(gen()))
        reconnect(true)
        assertThat(lastCall("session.resume").getJSONObject("params").getString("session_id")).isEqualTo("stored-1")
        feed(reply("session.resume") { copy(errorCode = 4004, errorMessage = "session not found") })
        assertThat(state.storedId).isNull()
    }

    @Test
    fun `reconnect after turn error or mismatched transcript does not mark turn done with previous answer`() {
        connect()
        ask("new question")
        created()
        feed(reply("prompt.submit"))
        feed(AssistantInput.Closed(gen()))
        reconnect(true)
        feed(reply("session.resume") {
            copy(sessionId = "live-2", storedId = "stored-1", running = false, status = "error", lastQuestion = "old question", lastAnswer = "old answer")
        })
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.FAILED)

        state = AssistantState()
        sent.clear()
        effects.clear()
        connect()
        ask("second question")
        created()
        feed(reply("prompt.submit"))
        feed(AssistantInput.Closed(gen()))
        reconnect(true)
        feed(reply("session.resume") {
            copy(sessionId = "live-3", storedId = "stored-1", running = false, lastQuestion = "first question", lastAnswer = "first answer")
        })
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.FAILED)
        assertThat(state.turns.single().final).isNull()
    }

    @Test
    fun `out-of-order delta chunks are buffered and reassembled without losing prefix`() {
        connect()
        ask("hi")
        created()
        feed(reply("prompt.submit"))
        feed(
            frame(AssistantFrame.Delta("live-1", "world", segment = 0, offset = 6)),
            frame(AssistantFrame.Delta("live-1", "hello ", segment = 0, offset = 0)),
        )
        assertThat(state.turns.single().answer).isEqualTo("hello world")
    }

    @Test
    fun `hiding while minting closes immediately and drops late ticket`() {
        feed(AssistantInput.Shown(true))
        assertThat(state.link).isInstanceOf(AssistantLink.Minting::class.java)
        val mintGen = gen()
        feed(AssistantInput.Shown(false))
        assertThat(state.link).isEqualTo(AssistantLink.Idle)
        effects.clear()
        feed(AssistantInput.Ticket(mintGen, TicketResult("late-ticket")))
        assertThat(effects.filterIsInstance<AssistantEffect.Dial>()).isEmpty()
    }
}
