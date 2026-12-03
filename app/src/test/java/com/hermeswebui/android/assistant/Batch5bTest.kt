package com.hermeswebui.android.assistant

import androidx.compose.ui.geometry.Offset
import com.hermeswebui.android.webapp.ClarifyQuestion
import com.hermeswebui.android.webapp.GatewayEvent
import com.hermeswebui.android.webapp.RpcId
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Batch5bTest {

    @Test
    fun `F1 AnswerClarify encodes JSON-RPC answers and clears pending request`() {
        val rpcId = RpcId.of("clarify-1")!!
        val clarify = GatewayEvent.ClarifyRequested(
            sessionId = "rt-1",
            rpcId = rpcId,
            questions = listOf(
                ClarifyQuestion(qid = "q1", question = "Which env?", choices = listOf("staging", "prod")),
                ClarifyQuestion(qid = "q2", question = "Region?", choices = emptyList()),
            ),
        )
        val initial = AssistantState(
            link = AssistantLink.Ready,
            runtimeId = "rt-1",
            requests = listOf(clarify),
        )

        val (next, effects) = AssistantMachine.reduce(
            initial,
            AssistantInput.AnswerClarify(rpcId, mapOf("q1" to "staging", "q2" to "ap-northeast-2")),
        )

        assertTrue("Clarify request must be removed after answering", next.requests.isEmpty())
        val sent = effects.filterIsInstance<AssistantEffect.Send>().single()
        val json = JSONObject(sent.frame)
        assertEquals("2.0", json.getString("jsonrpc"))
        assertEquals("clarify-1", json.getString("id"))
        val answers = json.getJSONObject("result").getJSONObject("answers")
        assertEquals("staging", answers.getString("q1"))
        assertEquals("ap-northeast-2", answers.getString("q2"))
    }

    @Test
    fun `F1 clarifyAnswer returns null when questions have no qid or blank answers`() {
        val noQid = GatewayEvent.ClarifyRequested(
            sessionId = "rt-1",
            rpcId = RpcId.of("c-2")!!,
            questions = listOf(ClarifyQuestion(qid = null, question = "No qid")),
        )
        assertNull(AssistantProtocol.clarifyAnswer(noQid, mapOf("q1" to "yes")))

        val withQid = GatewayEvent.ClarifyRequested(
            sessionId = "rt-1",
            rpcId = RpcId.of("c-3")!!,
            questions = listOf(ClarifyQuestion(qid = "q1", question = "Yes or no?")),
        )
        assertNull(AssistantProtocol.clarifyAnswer(withQid, mapOf("q1" to "   ")))
    }

    @Test
    fun `F3 isLinkConnecting is true only for Minting Connecting Attaching`() {
        assertTrue(AssistantCommon.isLinkConnecting(AssistantLink.Minting(0)))
        assertTrue(AssistantCommon.isLinkConnecting(AssistantLink.Connecting(0)))
        assertTrue(AssistantCommon.isLinkConnecting(AssistantLink.Attaching(0)))
        assertFalse(AssistantCommon.isLinkConnecting(AssistantLink.Ready))
        assertFalse(AssistantCommon.isLinkConnecting(AssistantLink.SignedOut))
        assertFalse(AssistantCommon.isLinkConnecting(AssistantLink.Unsupported))
        assertFalse(AssistantCommon.isLinkConnecting(AssistantLink.Idle))
        assertFalse(AssistantCommon.isLinkConnecting(AssistantLink.Backoff(1)))
    }

    @Test
    fun `F4 failed SOUL read does not poison souls cache while successful read caches`() {
        val state = AssistantState(
            link = AssistantLink.Ready,
            calls = mapOf(1 to PendingCall.Soul("bot-a"), 2 to PendingCall.Soul("bot-a")),
        )

        val (afterFail, _) = AssistantMachine.reduce(
            state,
            AssistantInput.Received(state.gen, AssistantFrame.Reply(id = 1, errorCode = 500, soul = null)),
        )
        assertFalse("Failed SOUL fetch must not cache empty string", afterFail.souls.containsKey("bot-a"))

        val (afterSuccess, _) = AssistantMachine.reduce(
            afterFail,
            AssistantInput.Received(afterFail.gen, AssistantFrame.Reply(id = 2, soul = "Helpful bot")),
        )
        assertEquals("Helpful bot", afterSuccess.souls["bot-a"])
    }

    @Test
    fun `F6 clampPanOffset keeps zoomed image within viewport bounds`() {
        assertEquals(Offset.Zero, clampPanOffset(Offset(500f, -500f), scale = 1f, viewportWidth = 1000f, viewportHeight = 2000f))

        // At 2x scale on 1000x2000 viewport, max pan is +/-500 horizontally and +/-1000 vertically
        val clamped = clampPanOffset(Offset(900f, -1500f), scale = 2f, viewportWidth = 1000f, viewportHeight = 2000f)
        assertEquals(Offset(500f, -1000f), clamped)

        val inside = clampPanOffset(Offset(-200f, 300f), scale = 2f, viewportWidth = 1000f, viewportHeight = 2000f)
        assertEquals(Offset(-200f, 300f), inside)
    }

    @Test
    fun `D1 follow-up IncrementalExtractor matches full AssistantMedia extract character by character`() {
        val sample = buildString {
            append("Intro paragraph before any media.\n\n")
            append("@image: /tmp/a.png\n")
            append("First photo caption.\n\n")
            append("Here is ![diagram](https://example.test/diagram.webp) inline.\n\n")
            append("[image]\n")
            append("Delivered file MEDIA:/var/out/chart.png.\n\n")
            append("Duplicate ![again](https://example.test/diagram.webp) and tail text without newline")
        }

        val extractor = AssistantMedia.IncrementalExtractor()
        for (len in 1..sample.length) {
            val prefix = sample.substring(0, len)
            val incremental = extractor.extract(prefix)
            val full = AssistantMedia.extract(prefix)
            assertEquals("Cleaned text diverged at len=$len", full.text, incremental.text)
            assertEquals("Sources diverged at len=$len", full.sources, incremental.sources)
        }
    }
}
