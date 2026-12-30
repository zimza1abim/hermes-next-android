package com.hermeswebui.android.assistant.voice

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** What a finished call leaves in its chat, and how the chat reads it back. */
class CallRecordTest {

    private val said = listOf(
        VoiceLine(Speaker.BOT, "여보세요"),
        VoiceLine(Speaker.ME, "서버 디스크 얼마나 남았어?"),
        VoiceLine(Speaker.BOT, "132GB\n남았어."),
    )

    @Test
    fun `a new chat's record starts with the person's words, which it is titled from`() {
        val text = CallRecord.text("02:11", "Nova", said, titled = false)
        assertThat(text.lines().first()).isEqualTo("나: 서버 디스크 얼마나 남았어?")
        assertThat(text).contains("\nNova: 132GB 남았어.\n\n[음성 통화 02:11 · Nova] ")
        assertThat(CallRecord.text("02:11", "Nova", said, titled = true)).startsWith("Nova: 여보세요\n나: ")
    }

    @Test
    fun `it asks for the point, what was asked for and what is left, and for nothing to be done again`() {
        val text = CallRecord.text("02:11", "Nova", said, titled = true)
        listOf("핵심", "지시한 것", "남은 일", "새로 실행하거나 찾아보지 말고", "잡담뿐이면").forEach { assertThat(text).contains(it) }
    }

    @Test
    fun `the chat reads back the call it kept`() {
        listOf("Nova", "서버 [집]", null).forEach { bot ->
            val call = CallRecord.parse(CallRecord.text("02:11", bot, said, titled = true))!!
            assertThat(call.clock).isEqualTo("02:11")
            assertThat(call.lines).containsExactly(said[0], said[1], VoiceLine(Speaker.BOT, "132GB 남았어.")).inOrder()
        }
    }

    @Test
    fun `calls kept by earlier versions are read too`() {
        val call = CallRecord.parse("나: 안녕\nNova: 응, 안녕\n\n[음성 통화 00:07 · Nova] 이 통화를 두 문장으로 요약해 줘.")
        assertThat(call).isEqualTo(CallRecord("00:07", listOf(VoiceLine(Speaker.ME, "안녕"), VoiceLine(Speaker.BOT, "응, 안녕"))))
    }

    @Test
    fun `any other message is not a call`() {
        listOf("", "안녕", "나: 안녕", "[음성 통화 00:07 · Nova] 이게 뭐야?", "어제 봤는데\n\n[음성 통화 기록] 이거 뭐야?", "그냥 글\n\n[음성 통화 00:07] 뭐야?")
            .forEach { assertThat(CallRecord.parse(it)).isNull() }
    }

    @Test
    fun `a call in which the person said nothing leaves nothing`() {
        assertThat(CallRecord.text("00:04", "Nova", listOf(VoiceLine(Speaker.BOT, "여보세요"), VoiceLine(Speaker.ME, "  ")), titled = false)).isEmpty()
        assertThat(CallRecord.text("00:04", "Nova", emptyList(), titled = true)).isEmpty()
    }

    @Test
    fun `a long call is kept far past the sixty lines it used to be cut to`() {
        val long = (1..300).map { VoiceLine(if (it % 2 == 0) Speaker.BOT else Speaker.ME, "$it 번째 말이에요. 조금 길게 이어집니다.") }
        assertThat(CallRecord.parse(CallRecord.text("41:00", "Nova", long, titled = true))!!.lines).hasSize(300)
        val endless = (1..3_000).map { VoiceLine(if (it % 2 == 0) Speaker.BOT else Speaker.ME, "$it 번째 말이에요. 조금 길게 이어집니다.") }
        val kept = CallRecord.parse(CallRecord.text("99:00", "Nova", endless, titled = true))!!.lines
        assertThat(kept.sumOf { it.text.length }).isAtMost(CallRecord.MAX_CHARS)
        assertThat(kept.last().text).startsWith("3000 ")
    }
}
