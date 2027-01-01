package com.hermeswebui.android.assistant.voice

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.StringResolver
import org.junit.Test

/** What the captions of a call show at each point of it. */
class CaptionModelTest {
    private val strings = StringResolver { id, _ -> "text-$id" }
    private val talk = listOf(VoiceLine(Speaker.ME, "내일 일정 알려 줘"), VoiceLine(Speaker.BOT, "잠깐만요."))

    private fun model(state: VoiceState, mark: InterruptMark? = null, live: String = "") = captionModel(state, "노바", mark, interruptedRecently = mark != null, liveBotText = live, clock = "01:20", strings = strings)
    private fun lines(state: VoiceState, mark: InterruptMark? = null, live: String = "") = (model(state, mark, live) as CaptionModel.Lines).items
    private fun roles(state: VoiceState, mark: InterruptMark? = null, live: String = "") = lines(state, mark, live).map { it.role }

    @Test
    fun `before and after the talk one line stands in the middle`() {
        listOf(VoicePhase.Idle, VoicePhase.Connecting, VoicePhase.Reconnecting(null)).forEach { assertThat(model(VoiceState(it))).isInstanceOf(CaptionModel.Centered::class.java) }
        val ended = model(VoiceState(VoicePhase.Ended(VoiceEndReason.QUOTA), endReason = VoiceEndReason.QUOTA, notice = "오늘 쓸 만큼 썼어요")) as CaptionModel.Centered
        assertThat(ended.subtitle).isEqualTo("01:20")
        assertThat(ended.hint).isEqualTo("오늘 쓸 만큼 썼어요")
        assertThat((model(VoiceState(VoicePhase.Ended(VoiceEndReason.USER), endReason = VoiceEndReason.USER)) as CaptionModel.Centered).hint).isEmpty()
    }

    @Test
    fun `what the bot says stays until it was heard, also when the text is through before the sound`() {
        val speaking = VoiceState(VoicePhase.ModelSpeaking, transcript = talk, botPartial = "내일은 회의가")
        assertThat(lines(speaking).last()).isEqualTo(CaptionItem("bot-live", CaptionRole.BOT_LIVE, "내일은 회의가"))
        // The text was taken over into the talk already, its sound is still being played.
        val playing = VoiceState(VoicePhase.Listening, transcript = talk, queuedChunks = 3)
        assertThat(lines(playing, live = "내일은 회의가 두 개예요.").last().text).isEqualTo("내일은 회의가 두 개예요.")
        // A word put in while it is played does not take it away.
        assertThat(roles(playing.copy(myPartial = "응"), live = "내일은 회의가 두 개예요.")).containsExactly(CaptionRole.USER, CaptionRole.BOT_LIVE).inOrder()
    }

    @Test
    fun `cut short, it shows what was not said any more and listens`() {
        val cut = lines(VoiceState(VoicePhase.Listening, transcript = talk, myPartial = "아니"), InterruptMark(4, "내일은 회의가 두 개", revealedChars = 4, atMs = 0))
        assertThat(cut.map { it.role }).containsExactly(CaptionRole.BOT_CUT, CaptionRole.USER_LIVE, CaptionRole.HINT).inOrder()
        assertThat(cut.first().cutFrom).isEqualTo(4)
        assertThat(cut[1].text).isEqualTo("아니")
    }

    @Test
    fun `while Hermes is asked, what was wanted and what is being done stand there`() {
        val asked = lines(VoiceState(VoicePhase.Delegating("7", "일정 확인", 0), transcript = talk))
        assertThat(asked.map { it.role }).containsExactly(CaptionRole.USER, CaptionRole.BOT, CaptionRole.CHIP).inOrder()
        assertThat(asked.first().text).isEqualTo("내일 일정 알려 줘")
        assertThat(asked.last().text).isEqualTo("text-${R.string.voice_working_calendar}")
    }

    @Test
    fun `listening says so, and a closed microphone too`() {
        assertThat(lines(VoiceState(VoicePhase.Listening)).last().text).isEqualTo("text-${R.string.voice_status_listening}")
        assertThat(lines(VoiceState(VoicePhase.Listening, myPartial = "그")).last().text).isEqualTo("text-${R.string.voice_caption_me_speaking}")
        assertThat(lines(VoiceState(VoicePhase.Listening, awaitingReply = true)).last().text).isEqualTo("text-${R.string.voice_status_thinking}")
        assertThat(roles(VoiceState(VoicePhase.Listening, muted = true, transcript = talk))).containsExactly(CaptionRole.PAST, CaptionRole.NOTICE, CaptionRole.HINT).inOrder()
    }
}
