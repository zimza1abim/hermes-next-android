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

        // A call waits for this, for a moment, so its bot knows itself.
        assertThat(state.reading).isTrue()

        feed(reply("profiles.describe") { copy(soul = "내 이름은 winter. 반말로 다정하게.", role = "서버를 돌봐요") })
        assertThat(state.reading).isFalse()
        assertThat(state.roles["nova"]).isEqualTo("서버를 돌봐요")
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
        val record = "나: 안녕\nNova: 응, 안녕\n\n[음성 통화 02:11 · Nova] 정리해 줘."
        // The regression: this used to be a local-only note, so it never reached the server and the call
        // was absent from every session list once the screen was refreshed.
        feed(AssistantInput.Ask("voice-call-1", AssistantMode.ASK, record, record))

        assertThat(state.turns.single().question).isEqualTo(record)
        assertThat(lastCall("session.create")).isNotNull()
        created()
        val submit = lastCall("prompt.submit").getJSONObject("params")
        assertThat(submit.getString("text")).isEqualTo(record)
        // Its answer is a summary to read, not something to say.
        assertThat(submit.has("surface")).isFalse()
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
    fun `a question with a link is known again under all the server read for it`() {
        connect(authority = false)
        ask("what time is it @url:https://a.com/x")
        created()
        feed(AssistantInput.Closed(gen()))
        reconnect(false)
        val submits = sent.count { it.optString("method") == "prompt.submit" }
        feed(reply("session.resume") {
            copy(sessionId = "live-2", running = false, lastQuestion = "what time is it @url:https://a.com/x\n\n--- Attached Context ---\n\n🌐 @url:https://a.com/x (9 tokens)\n# A page", lastAnswer = "Noon")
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
    fun `a new chat begun while the one before is opened again stays a new chat`() {
        connect()
        ask()
        created()
        feed(frame(AssistantFrame.Completed("live-1", TurnOutcome.COMPLETE, "ok", null)))
        feed(AssistantInput.Closed(gen()))
        reconnect(true)
        val late = reply("session.resume") { copy(sessionId = "live-2", storedId = "stored-1", history = listOf(HistoryRow(HistoryRole.USER, "hello"))) }
        feed(AssistantInput.NewChat)
        feed(late)
        assertThat(state.storedId).isNull()
        assertThat(state.runtimeId).isNull()
        assertThat(state.history).isEmpty()
        // The next question makes a chat of its own.
        ask("something else", id = "turn-2")
        assertThat(sent.last().getString("method")).isEqualTo("session.create")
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
        feed(frame(AssistantFrame.Started("live-1", generation = 3)))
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
    fun `a file is named in the question, and a question asked again names it only once`() {
        connect()
        feed(AssistantInput.Ask("turn-1", AssistantMode.ASK, "sum it up", "sum it up", images = listOf("f1")))
        created()
        fun attached(ref: String) = wire("""{"jsonrpc":"2.0","id":${attachIds().last().id},"result":{"attached":true,"name":"a.pdf","path":"/w/a.pdf","ref_path":"a.pdf","ref_text":"$ref","uploaded":true}}""")
        attached("@file:up/a.pdf")
        val first = lastCall("prompt.submit").getJSONObject("params")
        assertThat(first.getString("text")).isEqualTo("sum it up\n@file:up/a.pdf")
        // It is no photo: only its name goes along.
        assertThat(first.has("attachments")).isFalse()
        assertThat(state.turns.single().question).isEqualTo("sum it up")
        feed(reply("prompt.submit") { copy(errorCode = 5000, errorMessage = "boom") })
        feed(AssistantInput.Again("turn-1", "turn-2"))
        attached("@file:up/a-2.pdf")
        assertThat(lastCall("prompt.submit").getJSONObject("params").getString("text")).isEqualTo("sum it up\n@file:up/a-2.pdf")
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

    // --- what happened while the phone was away ---

    /** A frame as it comes over the wire. */
    private fun wire(json: String) = feed(frame(AssistantProtocol.parse(json)!!))
    private fun event(type: String, seq: Int, payload: String = "{}", session: String = "live-1", epoch: String = "E", run: Int = 7) =
        """{"type":"$type","session_id":"$session","seq":$seq,"replay_epoch":"$epoch","execution_generation":$run,"payload":$payload}"""
    private fun live(vararg events: String) = events.forEach { live(it) }
    private fun live(event: String) = wire("""{"jsonrpc":"2.0","method":"event","params":$event}""")
    private fun chunk(text: String, offset: Int) = """{"text":"$text","segment":0,"offset":$offset}"""
    private fun answered(method: String, result: String) = wire("""{"jsonrpc":"2.0","id":${lastCall(method).getInt("id")},"result":$result}""")
    private fun resumed(extra: String = "", session: String = "live-1") = answered("session.resume",
        """{"session_id":"$session","stored_session_id":"stored-1","running":true,"replay_epoch":"E","messages":[]$extra}""")

    /** An answer of which "가나" arrived before the line went. */
    private fun cutOff() {
        connect()
        ask()
        created()
        feed(reply("prompt.submit"))
        live(event("message.start", 10))
        live(event("message.delta", 11, chunk("가나", 0)))
        feed(AssistantInput.Closed(gen()))
        reconnect(true)
    }

    @Test
    fun `what was written while the line was down is put in where it belongs`() {
        cutOff()
        resumed()
        val asked = lastCall("session.events.since").getJSONObject("params")
        assertThat(asked.getLong("last_seen")).isEqualTo(11)
        assertThat(asked.getString("replay_epoch")).isEqualTo("E")
        // The answer goes on before the missed part is here. Put in at once, it would leave a hole for good.
        live(event("message.delta", 14, chunk("사아", 6)))
        live(event("message.delta", 15, chunk("자차", 8)))
        assertThat(state.turns.single().answer).isEqualTo("가나")
        answered("session.events.since", """{"events":[${event("message.delta", 12, chunk("다라", 2))},${event("tool.start", 13)},
            ${event("message.delta", 13, chunk("마바", 4))},${event("message.delta", 14, chunk("사아", 6))}],"snapshot_required":false}""")
        assertThat(state.turns.single().answer).isEqualTo("가나다라마바사아자차")
        live(event("message.delta", 16, chunk("카", 10)))
        assertThat(state.turns.single().answer).isEqualTo("가나다라마바사아자차카")
        assertThat(state.held).isEmpty()
    }

    private fun tool(type: String, seq: Int, id: String?, name: String, detail: String? = null) = event("tool.$type", seq,
        """{"name":"$name"${id?.let { ",\"tool_id\":\"$it\"" }.orEmpty()}${detail?.let { ",\"context\":\"$it\"" }.orEmpty()}}""")

    @Test
    fun `the tool in use is known from its start to its end`() {
        cutOff()
        resumed()
        answered("session.events.since", """{"events":[],"snapshot_required":false}""")
        fun now() = state.turns.single().work.tools.filter { it.running }.map { it.name to it.detail }
        live(tool("generating", 12, null, "terminal"))
        assertThat(now()).containsExactly("terminal" to null)
        live(tool("start", 13, "t1", "terminal", "grep -r blush ."))
        assertThat(now()).containsExactly("terminal" to "grep -r blush .")
        live(tool("start", 14, "t2", "read_file", "a.css"))
        live(tool("complete", 15, "t1", "terminal"))
        assertThat(now()).containsExactly("read_file" to "a.css")
        live(event("message.complete", 16, """{"status":"complete","text":"끝"}"""))
        assertThat(now()).isEmpty()
    }

    @Test
    fun `after a break the tool in use is the one the stream tells of, not the one from before`() {
        cutOff()
        resumed()
        // Meanwhile one tool came and went and another began.
        live(tool("start", 16, "t3", "web_search", "blush pink"))
        answered("session.events.since", """{"events":[${tool("start", 12, "t1", "terminal")},${tool("complete", 13, "t1", "terminal")},
            ${tool("start", 14, "t2", "read_file")},${tool("complete", 15, "t2", "read_file")}],"snapshot_required":false}""")
        assertThat(state.turns.single().work.tool?.name).isEqualTo("web_search")
        assertThat(state.turns.single().work.tools.map { it.name }).containsExactly("terminal", "read_file", "web_search").inOrder()
        feed(AssistantInput.Closed(gen()))
        assertThat(state.turns.single().work.tool).isNull()
        // It is still at it when the line is back, and only the stream says so.
        reconnect(true)
        resumed()
        answered("session.events.since", """{"events":[${tool("start", 17, "t4", "terminal", "make")}],"snapshot_required":false}""")
        assertThat(state.turns.single().work.tool).isEqualTo(ToolUse("t4", "terminal", "make"))
    }

    private fun thinks(seq: Int, text: String, type: String = "delta") = event("reasoning.$type", seq, """{"text":"$text"}""")

    @Test
    fun `what the bot thinks is told as it thinks it, and is over once it does something`() {
        cutOff()
        resumed()
        answered("session.events.since", """{"events":[],"snapshot_required":false}""")
        fun work() = state.turns.single().work
        live(event("reasoning.started", 12))
        assertThat(work().thought!!.text).isEmpty()
        live(thinks(13, "CSS를 "), thinks(14, "넣는 곳은?"))
        assertThat(work().thought!!.text).isEqualTo("CSS를 넣는 곳은?")
        live(tool("start", 15, "t1", "read_file", "a.ts"))
        assertThat(work().thought).isNull()
        live(tool("complete", 16, "t1", "read_file"), thinks(17, "찾았다."), event("message.delta", 18, chunk("다라", 2)))
        assertThat(work().thought).isNull()
        assertThat(work().steps).containsExactly(Thought("CSS를 넣는 곳은?", open = false, from = 12), ToolUse("t1", "read_file", "a.ts", running = false), Thought("찾았다.", open = false, from = 17)).inOrder()
        // The words of a spinner are nobody's thought.
        assertThat(AssistantProtocol.parse("""{"jsonrpc":"2.0","method":"event","params":${event("thinking.delta", 19, """{"text":"(◕‿◕) pondering"}""")}}""")).isNull()
        live(event("status.update", 20, """{"kind":"compacting","text":"…"}"""))
        assertThat(work().tidying).isTrue()
        live(event("status.update", 21, """{"kind":"compacted","text":"…"}"""))
        assertThat(work().tidying).isFalse()
    }

    @Test
    fun `a thought the line cut in two is told once`() {
        cutOff()
        resumed()
        answered("session.events.since", """{"events":[],"snapshot_required":false}""")
        live(tool("start", 12, "t1", "terminal", "ls"), tool("complete", 13, "t1", "terminal"), thinks(14, "하나 "))
        feed(AssistantInput.Closed(gen()))
        reconnect(true)
        resumed()
        live(thinks(16, "셋"))
        answered("session.events.since", """{"events":[${tool("start", 12, "t1", "terminal", "ls")},${tool("complete", 13, "t1", "terminal")},${thinks(14, "하나 ")},${thinks(15, "둘 ")},${thinks(16, "셋")}],"snapshot_required":false}""")
        assertThat(state.turns.single().work.steps).containsExactly(ToolUse("t1", "terminal", "ls", running = false), Thought("하나 둘 셋", open = true, from = 14)).inOrder()
    }

    @Test
    fun `what another device asks in the open chat is shown with its answer`() {
        connect()
        feed(AssistantInput.OpenChat("stored-1", "chat"))
        feed(reply("session.resume") { copy(sessionId = "live-1", storedId = "stored-1", running = false, history = emptyList()) })
        live(event("message.start", 1, """{"user_text":"이거 봐 줘 @url:https://a.com/x","user_submission_id":"elsewhere"}"""), event("message.delta", 2, chunk("볼게", 0)))
        assertThat(state.turns.single().question).isEqualTo("이거 봐 줘 https://a.com/x")
        assertThat(state.turns.single().answer).isEqualTo("볼게")
        // This phone's own question is on screen already.
        live(event("message.complete", 3, """{"status":"complete","text":"볼게"}"""))
        ask("내 질문", "mine")
        live(event("message.start", 4, """{"user_text":"내 질문","user_submission_id":"mine"}"""))
        assertThat(state.turns.map { it.question }).containsExactly("이거 봐 줘 https://a.com/x", "내 질문").inOrder()
    }

    @Test
    fun `a question the opened chat already ends with is not shown twice`() {
        connect()
        feed(AssistantInput.OpenChat("stored-1", "chat"))
        feed(reply("session.resume") { copy(sessionId = "live-1", storedId = "stored-1", running = false, history = listOf(HistoryRow(HistoryRole.USER, "이거 봐 줘"))) })
        live(event("message.start", 1, """{"user_text":"이거 봐 줘"}"""), event("message.delta", 2, chunk("볼게", 0)))
        assertThat(state.turns.single().question).isEmpty()
        assertThat(state.turns.single().answer).isEqualTo("볼게")
    }

    @Test
    fun `an answer already running when its chat is opened is read from its beginning`() {
        connect()
        feed(AssistantInput.OpenChat("stored-1", "chat"))
        resumed()
        assertThat(lastCall("session.events.since").getJSONObject("params").getLong("last_seen")).isEqualTo(0)
        // The stream also holds the answer before this one.
        answered("session.events.since", """{"events":[${event("message.start", 1)},${event("message.delta", 2, chunk("지난 답", 0))},${event("message.complete", 3)},
            ${event("message.start", 4)},${event("message.delta", 5, chunk("이번 답", 0))}],"snapshot_required":false}""")
        assertThat(state.turns.single().answer).isEqualTo("이번 답")
    }

    @Test
    fun `without the missed events the answer goes on and its final text sets it right`() {
        cutOff()
        resumed()
        live(event("message.delta", 14, chunk("사아", 6)))
        answered("session.events.since", """{"events":[],"snapshot_required":true}""")
        assertThat(state.held).isEmpty()
        live(event("message.complete", 20, """{"text":"가나다라마바사아","status":"complete"}"""))
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.DONE)
        assertThat(state.turns.single().answer).isEqualTo("가나다라마바사아")
    }

    @Test
    fun `a late replay does not write into another answer`() {
        cutOff()
        resumed()
        val replay = lastCall("session.events.since").getInt("id")
        live(event("message.complete", 20, """{"text":"끝","status":"complete"}"""))
        ask("다음", id = "turn-2")
        feed(reply("prompt.submit"))
        live(event("message.start", 21))
        live(event("message.delta", 22, chunk("새 답", 0)))
        wire("""{"jsonrpc":"2.0","id":$replay,"result":{"events":[${event("message.delta", 12, chunk("다라", 2))}],"snapshot_required":false}}""")
        assertThat(state.turns.map { it.answer }).containsExactly("끝", "새 답").inOrder()
    }

    @Test
    fun `an allowance goes as far as was picked, and never further than was offered`() {
        cutOff()
        resumed(""","open_requests":[{"id":"q-1","method":"approval","params":{"session_id":"live-1","command":"git push","request_id":"r1","why":"A rule asks","choices":["once","session","deny"]}}]""")
        val request = state.requests.single() as com.hermeswebui.android.webapp.GatewayEvent.ApprovalRequested
        assertThat(request.why).isEqualTo("A rule asks")
        val before = sent.size
        feed(AssistantInput.Approve(request.rpcId, allow = true, com.hermeswebui.android.webapp.ApprovalChoice.ALWAYS))
        assertThat(sent).hasSize(before)
        assertThat(state.requests).containsExactly(request)
        feed(AssistantInput.Approve(request.rpcId, allow = true, com.hermeswebui.android.webapp.ApprovalChoice.SESSION))
        assertThat(sent.last().getJSONObject("result").getString("choice")).isEqualTo("session")
        assertThat(state.requests).isEmpty()
    }

    @Test
    fun `an approval that waits is still there after a reconnect`() {
        cutOff()
        assertThat(state.requests).isEmpty()
        resumed(""","open_requests":[{"id":"q-1","method":"approval","params":{"session_id":"live-1","command":"git push","request_id":"r1","choices":["once","deny"]}}]""")
        val request = state.requests.single() as com.hermeswebui.android.webapp.GatewayEvent.ApprovalRequested
        assertThat(request.command).isEqualTo("git push")
        feed(AssistantInput.Approve(request.rpcId, allow = true))
        assertThat(state.requests).isEmpty()
        assertThat(sent.last().getString("id")).isEqualTo("q-1")
    }

    @Test
    fun `falling behind the stream resumes the chat instead of leaving the answer standing`() {
        connect()
        ask()
        created()
        feed(reply("prompt.submit"))
        live(event("message.start", 10))
        live(event("message.delta", 11, chunk("가나", 0)))
        val before = sent.count { it.optString("method") == "session.resume" }
        live(event("session.replay_gap", 40, """{"replay_epoch":"E","latest_seq":40}"""))
        live(event("session.replay_gap", 40, """{"replay_epoch":"E","latest_seq":40}"""))
        assertThat(sent.count { it.optString("method") == "session.resume" }).isEqualTo(before + 1)
        resumed()
        answered("session.events.since", """{"events":[${event("message.delta", 12, chunk("다라", 2))}],"snapshot_required":false}""")
        assertThat(state.turns.single().answer).isEqualTo("가나다라")
    }

    @Test
    fun `a legacy server hands over the running answer as it stands`() {
        connect(authority = false)
        feed(AssistantInput.OpenChat("stored-1", "chat"))
        answered("session.resume", """{"session_id":"live-1","session_key":"stored-1","running":true,"messages":[],"inflight":{"assistant":"지금까지","streaming":true}}""")
        assertThat(state.turns.single().answer).isEqualTo("지금까지")
        assertThat(sent.map { it.optString("method") }).doesNotContain("session.events.since")
        live("""{"type":"message.delta","session_id":"live-1","payload":{"text":" 쓴 글"}}""")
        assertThat(state.turns.single().answer).isEqualTo("지금까지 쓴 글")
    }

    // --- stopping and correcting the running answer ---

    /** An answer is being written as run 7: "가나다" so far. */
    private fun writing(authority: Boolean = true) {
        connect(authority)
        ask("여행 계획 짜 줘")
        created()
        feed(reply("prompt.submit"))
        live(event("message.start", 10))
        live(event("message.delta", 11, chunk("가나다", 0)))
    }
    private fun tell(text: String, id: String = "note-1", now: Boolean = true) = feed(AssistantInput.Ask(id, AssistantMode.ASK, text, text, now = now))
    private fun params(method: String) = lastCall(method).getJSONObject("params")
    private fun count(method: String) = sent.count { it.optString("method") == method }

    @Test
    fun `stop names the run it is for, or the server refuses it`() {
        writing()
        feed(AssistantInput.Stop)
        assertThat(params("session.interrupt").getInt("execution_generation")).isEqualTo(7)
        live(event("message.complete", 12, """{"text":"가나다","status":"interrupted"}"""))
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.STOPPED)
    }

    @Test
    fun `a stop before the run has a number goes out as soon as it has one`() {
        connect()
        ask()
        created()
        feed(reply("prompt.submit"))
        feed(AssistantInput.Stop)
        assertThat(count("session.interrupt")).isEqualTo(0)
        live(event("message.start", 10))
        assertThat(params("session.interrupt").getInt("execution_generation")).isEqualTo(7)
        live(event("message.delta", 11, chunk("가", 0)))
        assertThat(count("session.interrupt")).isEqualTo(1)
    }

    @Test
    fun `a legacy server is asked to stop without a number it does not know`() {
        connect(authority = false)
        ask()
        created()
        feed(reply("prompt.submit"))
        feed(AssistantInput.Stop)
        assertThat(params("session.interrupt").has("execution_generation")).isFalse()
    }

    @Test
    fun `an instruction goes into the running answer, which goes on under it`() {
        writing()
        tell("예산은 30만 원이야")
        assertThat(state.turns.last().status).isEqualTo(TurnStatus.STEERING)
        assertThat(params("session.redirect").getString("text")).isEqualTo("예산은 30만 원이야")
        assertThat(params("session.redirect").getInt("execution_generation")).isEqualTo(7)
        // Until the server took it, the answer grows where it was.
        live(event("message.delta", 12, chunk("라", 3)))
        assertThat(state.turns.first().answer).isEqualTo("가나다라")

        answered("session.redirect", """{"status":"redirected","text":"예산은 30만 원이야","execution_generation":7}""")
        val (before, after) = state.turns
        assertThat(before.status).isEqualTo(TurnStatus.DONE)
        assertThat(before.continued).isTrue()
        assertThat(state.activeTurn!!.id).isEqualTo(after.id)
        // The server counts the text on; what comes now belongs to the instruction, from its first letter.
        live(event("message.delta", 13, chunk("새로", 4)))
        live(event("message.delta", 14, chunk(" 짠 계획", 6)))
        assertThat(state.turns.map { it.answer }).containsExactly("가나다라", "새로 짠 계획").inOrder()
        live(event("message.complete", 15, """{"text":"새로 짠 계획입니다","status":"complete"}"""))
        assertThat(state.turns.map { it.answer }).containsExactly("가나다라", "새로 짠 계획입니다").inOrder()
        assertThat(state.busy).isFalse()
        // It was never sent a second time as a question.
        assertThat(count("prompt.submit")).isEqualTo(1)
    }

    @Test
    fun `an instruction the answer did not take is asked after it`() {
        writing()
        tell("영어로 써 줘")
        answered("session.redirect", """{"status":"rejected","text":"영어로 써 줘","execution_generation":7}""")
        assertThat(state.turns.last().status).isEqualTo(TurnStatus.QUEUED)
        assertThat(count("session.redirect")).isEqualTo(1)
        live(event("message.complete", 12, """{"text":"끝","status":"complete"}"""))
        assertThat(params("prompt.submit").getString("text")).isEqualTo("영어로 써 줘")
        assertThat(count("prompt.submit")).isEqualTo(2)
    }

    @Test
    fun `a waiting question can be put into the answer, and one meant for later waits`() {
        writing()
        tell("나중 질문", now = false)
        assertThat(state.turns.last().status).isEqualTo(TurnStatus.QUEUED)
        assertThat(count("session.redirect")).isEqualTo(0)
        feed(AssistantInput.Steer("note-1"))
        assertThat(state.turns.last().status).isEqualTo(TurnStatus.STEERING)
        assertThat(count("session.redirect")).isEqualTo(1)
    }

    @Test
    fun `an instruction stands right under the answer it corrects, before questions that wait`() {
        writing()
        tell("다음 질문", id = "later", now = false)
        tell("지시", id = "note")
        answered("session.redirect", """{"status":"redirected","text":"지시","execution_generation":7}""")
        assertThat(state.turns.map { it.id }).containsExactly("turn-1", "note", "later").inOrder()
    }

    @Test
    fun `an instruction given before the run has a number waits for it`() {
        connect()
        ask()
        created()
        feed(reply("prompt.submit"))
        tell("짧게")
        assertThat(count("session.redirect")).isEqualTo(0)
        live(event("message.start", 10))
        assertThat(params("session.redirect").getString("text")).isEqualTo("짧게")
    }

    @Test
    fun `an instruction whose fate is unknown is not sent twice on its own`() {
        writing()
        tell("짧게")
        feed(AssistantInput.Closed(gen()))
        assertThat(state.turns.last().status).isEqualTo(TurnStatus.FAILED)
        reconnect(true)
        resumed()
        assertThat(count("session.redirect")).isEqualTo(1)
        assertThat(count("prompt.submit")).isEqualTo(1)
    }

    @Test
    fun `after a reconnect the corrected answer does not take back the text before the instruction`() {
        writing()
        tell("짧게")
        answered("session.redirect", """{"status":"redirected","text":"짧게","execution_generation":7}""")
        live(event("message.delta", 12, chunk("새", 3)))
        feed(AssistantInput.Closed(gen()))
        reconnect(true)
        // The server restarted its stream: everything since the answer began comes again.
        answered("session.resume", """{"session_id":"live-1","stored_session_id":"stored-1","running":true,"replay_epoch":"F","execution_generation":7,"messages":[]}""")
        answered("session.events.since", """{"events":[${event("message.start", 1, epoch = "F")},${event("message.delta", 2, chunk("가나다새 글", 0), epoch = "F")}],"snapshot_required":false}""")
        assertThat(state.turns.map { it.answer }).containsExactly("가나다", "새 글").inOrder()
        feed(AssistantInput.Stop)
        assertThat(params("session.interrupt").getInt("execution_generation")).isEqualTo(7)
    }

    @Test
    fun `an answer for a call takes no typed instruction`() {
        connect()
        feed(AssistantInput.Ask("v", AssistantMode.ASK, "날씨", "날씨", surface = "voice-live"))
        created()
        feed(reply("prompt.submit"))
        live(event("message.start", 10))
        tell("짧게")
        assertThat(count("session.redirect")).isEqualTo(0)
        assertThat(state.turns.last().status).isEqualTo(TurnStatus.QUEUED)
    }

    /** An earlier chat is open, its socket dropped and came back, and the server could not open the chat again for now. */
    private fun chatNotOpened() {
        connect()
        feed(AssistantInput.OpenChat("stored-1", "chat"))
        feed(reply("session.resume") { copy(errorCode = 5000, errorMessage = "busy") })
        assertThat(state.runtimeId).isNull()
        assertThat(state.storedId).isEqualTo("stored-1")
    }

    @Test
    fun `a question after a chat could not be opened tries once more, and is not left waiting`() {
        chatNotOpened()
        ask("질문", "q1")
        assertThat(sent.count { it.optString("method") == "session.resume" }).isEqualTo(2)
        feed(reply("session.resume") { copy(errorCode = 5000, errorMessage = "busy") })
        // Not again and again on its own: the question says so, and can be asked again.
        assertThat(sent.count { it.optString("method") == "session.resume" }).isEqualTo(2)
        assertThat(state.turns.single().status).isEqualTo(TurnStatus.FAILED)
        assertThat(state.busy).isFalse()
        feed(AssistantInput.Again("q1", "q2"))
        feed(reply("session.resume") { copy(sessionId = "live-9", storedId = "stored-1", running = false, history = listOf(HistoryRow(HistoryRole.USER, "예전 질문"))) })
        assertThat(lastCall("prompt.submit").getJSONObject("params").getString("text")).isEqualTo("질문")
        assertThat(state.history.map { it.text }).containsExactly("예전 질문")
    }

    @Test
    fun `retry opens a chat that could not be opened, also while the socket is fine`() {
        chatNotOpened()
        feed(AssistantInput.Retry)
        assertThat(state.opening).isTrue()
        assertThat(sent.count { it.optString("method") == "session.resume" }).isEqualTo(2)
    }

    private fun kept(running: Boolean, vararg rows: String) = AssistantProtocol.parse(
        """{"jsonrpc":"2.0","id":${lastCall("session.resume").getInt("id")},"result":{"session_id":"live-2","stored_session_id":"stored-1","running":$running,"messages":[${rows.joinToString(",")}]}}""",
    )!!

    private val firstRound = arrayOf("""{"role":"user","text":"첫 질문"}""", """{"role":"assistant","text":"첫 답"}""")

    /** The second question left the phone, and the socket dropped before the server said it has it. */
    private fun secondQuestionUnconfirmed() {
        connect(authority = false)
        ask("첫 질문", "q1")
        created()
        live(event("message.start", 1), event("message.complete", 2, """{"status":"complete","text":"첫 답"}"""))
        ask("둘째 질문", "q2")
        feed(AssistantInput.Closed(gen()))
        assertThat(state.turns.last().status).isEqualTo(TurnStatus.UNKNOWN)
        reconnect(authority = false)
    }

    @Test
    fun `the answer to a question whose receipt was lost is still this phone's`() {
        secondQuestionUnconfirmed()
        feed(frame(kept(running = true, *firstRound, """{"role":"user","text":"둘째 질문"}""")))
        assertThat(state.turns.last().status).isEqualTo(TurnStatus.STREAMING)
        assertThat(state.turns.last().error).isNull()
    }

    @Test
    fun `a question of another device is not taken for the one whose receipt was lost`() {
        secondQuestionUnconfirmed()
        feed(frame(kept(running = true, *firstRound, """{"role":"user","text":"남의 질문"}""")))
        assertThat(state.turns.last().error).isEqualTo("다른 기기에서 대화가 진행 중이에요")
    }

    @Test
    fun `a question that arrived and got no answer is not called unsent`() {
        secondQuestionUnconfirmed()
        feed(frame(kept(running = false, *firstRound, """{"role":"user","text":"둘째 질문"}""")))
        assertThat(state.turns.last().error).isEqualTo("답변을 받지 못했어요")
    }

    @Test
    fun `with another server nothing of the one before is left, and its socket is closed`() {
        connect()
        ask()
        created()
        val before = gen()
        effects.clear()
        feed(AssistantInput.ServerChanged)
        assertThat(effects).contains(AssistantEffect.Close(before))
        assertThat(state.storedId).isNull()
        assertThat(state.runtimeId).isNull()
        assertThat(state.turns).isEmpty()
        // On screen, it goes on with the new one; what still comes from the old one is nobody's.
        assertThat(effects.filterIsInstance<AssistantEffect.Mint>().single().gen).isGreaterThan(before)
        feed(AssistantInput.Received(before, AssistantFrame.Ready(true)))
        assertThat(state.link).isInstanceOf(AssistantLink.Minting::class.java)
    }

    @Test
    fun `the server's own bot is asked about once its name is known, and nothing waits for that`() {
        connect()
        ask("질문", "q1")
        feed(AssistantInput.RefreshSoul(null))
        assertThat(sent.map { it.optString("method") }).containsAtLeast("profiles.list", "session.create")
        assertThat(state.reading).isTrue()
        feed(reply("profiles.list") { copy(profiles = listOf(ProfileRow("main", "메인", own = true, hasAvatar = false))) })
        assertThat(lastCall("profiles.describe").getJSONObject("params").getString("name")).isEqualTo("main")
    }

    @Test
    fun `without a list of bots nobody waits for what they are`() {
        connect()
        feed(AssistantInput.RefreshSoul(null))
        feed(reply("profiles.list") { copy(errorCode = 1, errorMessage = "no") })
        assertThat(state.reading).isFalse()
    }
}
