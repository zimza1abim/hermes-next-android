package com.hermeswebui.android.assistant.voice

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.assistant.AssistantInput
import com.hermeswebui.android.assistant.AssistantMachine
import com.hermeswebui.android.assistant.AssistantMode
import com.hermeswebui.android.assistant.AssistantState
import com.hermeswebui.android.assistant.AssistantTurn
import com.hermeswebui.android.assistant.HistoryRole
import com.hermeswebui.android.assistant.HistoryRow
import com.hermeswebui.android.assistant.TurnStatus
import org.junit.Test

/** A call from a new chat starts from nothing; one from a chat that has something in it knows what that was. */
class CallContextTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L

    private val backup = AssistantState(
        title = "백업", history = listOf(
            HistoryRow(HistoryRole.USER, "백업이 또 실패했어", now - 50 * minute),
            HistoryRow(HistoryRole.ASSISTANT, "**디스크**가 97% 찼어", now - 49 * minute),
        ),
        turns = listOf(AssistantTurn("t1", AssistantMode.ASK, "몇 개 지우면 돼?", "몇 개 지우면 돼?", TurnStatus.DONE,
            final = "3개면 돼. 지울까?", askedAt = now - 6 * minute, answeredAt = now - 5 * minute)),
    )

    @Test
    fun `a new chat gives the call nothing, whatever other chats there are`() {
        assertThat(CallContext.of(AssistantState()).lines).isEmpty()
        // Calling another bot opens a new chat with it: what was on screen is not that bot's to know.
        val other = AssistantMachine.reduce(backup, AssistantInput.SelectProfile("luna")).first
        assertThat(CallContext.of(other)).isEqualTo(CallContext.Memory())
    }

    @Test
    fun `an existing chat is given as it went, with when it was`() {
        val memory = CallContext.of(backup)
        assertThat(memory.lines).containsExactly(
            VoiceLine(Speaker.ME, "백업이 또 실패했어"), VoiceLine(Speaker.BOT, "디스크가 97% 찼어"),
            VoiceLine(Speaker.ME, "몇 개 지우면 돼?"), VoiceLine(Speaker.BOT, "3개면 돼. 지울까?"),
        ).inOrder()
        assertThat(memory.lastAt).isEqualTo(now - 5 * minute)
    }

    @Test
    fun `an answer still being written is not passed off as said`() {
        val asking = backup.copy(turns = backup.turns.map { it.copy(status = TurnStatus.STREAMING, final = null, segments = mapOf(0 to "3개면")) })
        assertThat(CallContext.of(asking).lines.last()).isEqualTo(VoiceLine(Speaker.ME, "몇 개 지우면 돼?"))
    }

    @Test
    fun `an earlier call is told as it was spoken, without its summary`() {
        val record = CallRecord.text("00:20", "하늘", listOf(VoiceLine(Speaker.ME, "일요일마다 지워 줘"), VoiceLine(Speaker.BOT, "다섯 개 남길게")), titled = true)
        val chat = AssistantState(history = listOf(
            HistoryRow(HistoryRole.USER, record), HistoryRow(HistoryRole.ASSISTANT, "핵심: 자동으로 지우기"), HistoryRow(HistoryRole.USER, "고마워"),
        ))
        assertThat(CallContext.of(chat).lines).containsExactly(
            VoiceLine(Speaker.ME, "일요일마다 지워 줘"), VoiceLine(Speaker.BOT, "다섯 개 남길게"), VoiceLine(Speaker.ME, "고마워"),
        ).inOrder()
    }

    @Test
    fun `pictures are left out, and an answer that was only one says nothing`() {
        val chat = AssistantState(history = listOf(
            HistoryRow(HistoryRole.USER, "@image:/home/me/secret/a.png\n이거 뭐야?"), HistoryRow(HistoryRole.ASSISTANT, "![그림](/home/me/secret/b.png)"),
            HistoryRow(HistoryRole.USER, "고마워"),
        ))
        assertThat(CallContext.of(chat).lines).containsExactly(VoiceLine(Speaker.ME, "이거 뭐야?\n고마워"))
    }

    @Test
    fun `it stays inside its budget and drops the oldest first`() {
        val lines = (1..60).map { VoiceLine(if (it % 2 == 0) Speaker.BOT else Speaker.ME, "$it " + "가".repeat(900)) }
        val kept = CallContext.newest(lines)
        assertThat(kept.sumOf { it.text.length }).isAtMost(CallContext.MAX_CHARS)
        assertThat(kept.last().text).startsWith("60 ")
        assertThat(kept.size).isLessThan(lines.size)
        assertThat(kept.all { it.text.length <= CallContext.LINE_CHARS }).isTrue()
    }

    @Test
    fun `one speaker's messages in a row become one, and a repeated one is written once`() {
        val kept = CallContext.newest(listOf(
            VoiceLine(Speaker.ME, "뭐 해?"), VoiceLine(Speaker.ME, "뭐 해?"), VoiceLine(Speaker.ME, "  바빠? "), VoiceLine(Speaker.BOT, " "),
        ))
        assertThat(kept).containsExactly(VoiceLine(Speaker.ME, "뭐 해?\n바빠?"))
    }

    @Test
    fun `the bot picks up the phone, it is not told the hour or to greet`() {
        val fresh = CallContext.opening(CallContext.Memory(), now)
        val going = CallContext.opening(CallContext.of(backup), now)
        listOf(fresh, going).forEach { opening ->
            assertThat(opening).contains("너는 받는 쪽이다")
            listOf("아침", "점심", "저녁", "오후", "늦은", "인사", "뭐 했어").forEach { assertThat(opening).doesNotContain(it) }
        }
        assertThat(fresh).contains("기다린다")
        assertThat(fresh).doesNotContain("채팅")
        assertThat(going).contains("위 채팅을 이어서 건 전화")
        assertThat(going).contains("마지막 대화는 방금 전이다")
    }

    @Test
    fun `a model that refuses turns reads the chat in its instructions instead`() {
        assertThat(LiveModel.entries.filterNot { it.takesHistory }).containsExactly(LiveModel.GEMINI_LIVE_1)
        val told = CallContext.told(CallContext.of(backup).lines)
        assertThat(told).contains("상대: 몇 개 지우면 돼?\n너: 3개면 돼. 지울까?")
        assertThat(PersonaBuilder.instructions("하늘", null, Persona.DEFAULT, before = told)).contains(told)
        assertThat(CallContext.told(emptyList())).isEmpty()
    }

    @Test
    fun `how long ago is told the way people say it`() {
        assertThat(CallContext.since(now + minute, now)).isEqualTo("방금 전")
        assertThat(CallContext.since(now - 59 * minute, now)).isEqualTo("방금 전")
        assertThat(CallContext.since(now - 130 * minute, now)).isEqualTo("2시간 전")
        assertThat(CallContext.since(now - 3 * 24 * 60 * minute, now)).isEqualTo("3일 전")
    }
}
