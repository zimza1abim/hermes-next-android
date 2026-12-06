package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The order the gateway streams an answer in — a normal run, a lost chunk, an offset jump, a segment
 * switch and the final text that replaces the stream — replayed through the machine's chunk buffer and
 * then through the reveal pacing. In every case the panel must keep growing and end on the final
 * answer, never freeze on a prefix. See [AssistantMachine.appendChunkWithOrder] and [RevealPacer].
 */
class AssistantStreamRevealTest {
    private val full = "안녕하세요. 지금 상태를 확인해서 바로 알려 드릴게요."

    // --- the answer as the machine assembles it ------------------------------------------------

    private var segments = emptyMap<Int, String>()
    private var pending = emptyMap<Int, Map<Int, String>>()
    private var final: String? = null

    private fun chunk(text: String, offset: Int, segment: Int = 0) {
        val (assembled, waiting) = AssistantMachine.appendChunkWithOrder(
            segments,
            pending,
            AssistantFrame.Delta("live", text, segment, offset),
        )
        segments = assembled
        pending = waiting
    }

    private fun completed(text: String? = null): String {
        segments = AssistantMachine.releasePendingChunks(segments, pending)
        pending = emptyMap()
        final = text
        return answer()
    }

    /** What the screen would read right now, and how many chunks it still holds back. */
    private fun answer(): String =
        AssistantTurn("turn-1", AssistantMode.ASK, "질문", "질문", segments = segments, final = final).answer
    private fun heldBack(): Int = pending.values.sumOf { it.size }

    // --- the reveal -----------------------------------------------------------------------------

    /** A fresh reveal, as a streaming turn's first composition begins (nothing on screen yet). */
    private fun reveal(): RevealPacer = RevealPacer()

    /** Runs frames of [stepMs] on the pacer for [ms] of screen time, as Compose would. */
    private fun run(pacer: RevealPacer, ms: Long, startAt: Long, stepMs: Long = 16): Long {
        var now = startAt
        val end = startAt + ms
        while (now < end) {
            now += stepMs
            pacer.tick(answer(), now)
        }
        return now
    }

    // --- tests ----------------------------------------------------------------------------------

    @Test
    fun `a normal stream keeps growing and ends on the whole answer`() {
        val pacer = reveal()
        var now = 0L
        var lastLength = 0
        // The server sends a few characters at a time, offsets running through the text.
        var at = 0
        while (at < full.length) {
            val end = (at + 4).coerceAtMost(full.length)
            chunk(full.substring(at, end), at)
            at = end
            now = run(pacer, 80, now)
            assertThat(pacer.visible.length).isAtLeast(lastLength)
            lastLength = pacer.visible.length
            assertThat(full.startsWith(pacer.visible)).isTrue()
        }
        now = run(pacer, 3_000, now)
        assertThat(pacer.visible).isEqualTo(full)
    }

    @Test
    fun `a lost chunk does not hold the rest of the answer`() {
        // The server streamed "안녕하" and "세요. ..." but the chunk that started the second half never
        // reached the phone: the offset jumps over it, and every later chunk is beyond the gap.
        chunk(full.substring(0, 3), 0)
        chunk(full.substring(3, 9), 9)
        assertThat(heldBack()).isEqualTo(1)

        chunk(full.substring(9, 15), 15)
        // The gap cannot be filled any more, so the queued text is joined on rather than held forever.
        assertThat(heldBack()).isEqualTo(0)
        assertThat(answer()).contains("세요")
        assertThat(answer()).isNotEqualTo(full.substring(0, 3))

        // And the panel itself keeps revealing it, ending on the whole answer the turn closes with.
        val pacer = reveal()
        var now = run(pacer, 3_000, 0)
        assertThat(pacer.visible).isEqualTo(answer())
        assertThat(pacer.visible).contains("세요")
        val finalAnswer = completed(full)
        now = run(pacer, 3_000, now)
        assertThat(finalAnswer).isEqualTo(full)
        assertThat(pacer.visible).isEqualTo(full)
    }

    @Test
    fun `an offset that jumps far ahead is joined, not dropped`() {
        chunk("안녕하세요", 0)
        chunk(" 바로 알려", 40)
        assertThat(answer()).isEqualTo("안녕하세요")

        chunk(" 드릴게요", 46)
        assertThat(heldBack()).isEqualTo(0)
        assertThat(answer()).contains("바로 알려")
        assertThat(answer()).endsWith("드릴게요")

        val pacer = reveal()
        val now = run(pacer, 3_000, 0)
        assertThat(pacer.visible).isEqualTo("안녕하세요 바로 알려 드릴게요")
        assertThat(now).isGreaterThan(0)
    }

    @Test
    fun `a segment switch keeps both parts`() {
        chunk("첫 번째 부분", 0, segment = 0)
        chunk("두 번째 부분", 0, segment = 1)
        val answer = answer()
        assertThat(answer).contains("첫 번째 부분")
        assertThat(answer).contains("두 번째 부분")

        val pacer = reveal()
        run(pacer, 3_000, 0)
        assertThat(pacer.visible).isEqualTo(answer)
    }

    @Test
    fun `the final text replaces the streamed text and is shown whole`() {
        chunk(full.substring(0, 12), 0)
        val pacer = reveal()
        var now = run(pacer, 200, 0)
        assertThat(pacer.visible.length).isLessThan(full.length)

        // The turn ends with the server's own text, which is not a prefix of what streamed.
        val answer = completed("확인했어요. 상태는 정상입니다.")
        assertThat(answer).isEqualTo("확인했어요. 상태는 정상입니다.")
        now = run(pacer, 3_000, now)
        assertThat(pacer.visible).isEqualTo(answer)
    }

    @Test
    fun `a reveal that has not moved for the stall limit shows everything at once`() {
        chunk(full.substring(0, 20), 0)
        val pacer = reveal()
        // The first frame paces a few characters; then no frame arrives for a whole stall (a stopped
        // frame clock, a backgrounded window). The next tick must not leave the rest waiting.
        pacer.tick(answer(), 0)
        assertThat(pacer.visible.length).isLessThan(20)
        pacer.tick(answer(), REVEAL_STALL_MS + 16)
        assertThat(pacer.visible).isEqualTo(answer())
    }

    @Test
    fun `a long quiet wait for the next chunk is paced, not dumped`() {
        chunk(full.substring(0, 6), 0)
        val pacer = reveal()
        pacer.tick(answer(), 0)
        // The model thought for a minute; the next chunk must still be revealed calmly.
        pacer.resume(60_000)
        chunk(full.substring(6, full.length), 6)
        pacer.tick(answer(), 60_016)
        assertThat(pacer.visible.length).isLessThan(full.length)
        run(pacer, 3_000, 60_016)
        assertThat(pacer.visible).isEqualTo(full)
    }

    @Test
    fun `the revealed text always parses to the same blocks as the whole answer`() {
        val parser = AssistantMarkdown.IncrementalParser()
        val pacer = reveal()
        var now = 0L
        var at = 0
        while (at < full.length) {
            val end = (at + 5).coerceAtMost(full.length)
            chunk(full.substring(at, end), at)
            at = end
            now = run(pacer, 30, now)
            // What the panel draws is the revealed prefix; its blocks must not lag behind it.
            assertThat(parser.parse(pacer.visible)).isEqualTo(AssistantMarkdown.parse(pacer.visible))
        }
    }
}
