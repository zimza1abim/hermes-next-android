package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** What a bot does for an answer, as the one watching is told. */
class BotWorkStepsTest {
    private fun tool(id: String, name: String, running: Boolean = true, detail: String? = null, took: Double? = null) = AssistantFrame.Tool("s", id, name, detail, running, took)
    private fun thinks(text: String, whole: Boolean = false) = AssistantFrame.Thinking("s", text, whole)

    @Test
    fun `a tool keeps what it was used on and gets how long it took`() {
        val work = BotWork().after(tool("", "terminal")).after(tool("1", "terminal", detail = "make")).after(tool("1", "terminal", running = false, took = 1.4))
        assertThat(work.steps).containsExactly(ToolUse("1", "terminal", "make", running = false, took = 1.4))
        assertThat(work.tool).isNull()
        // One that ended without a word of its beginning was used all the same.
        assertThat(BotWork().after(tool("2", "patch", running = false)).tools).hasSize(1)
    }

    @Test
    fun `of two tools at once the later one is told while both go on`() {
        val both = BotWork().after(tool("1", "web_search")).after(tool("2", "read_file"))
        assertThat(both.tool!!.id).isEqualTo("2")
        assertThat(both.after(tool("2", "read_file", running = false)).tool!!.id).isEqualTo("1")
    }

    @Test
    fun `a thought handed over whole replaces its pieces, and an empty one leaves nothing`() {
        assertThat(BotWork().after(thinks("하나")).after(thinks("하나 둘", whole = true)).thought!!.text).isEqualTo("하나 둘")
        assertThat(BotWork().after(thinks("")).settled().steps).isEmpty()
        assertThat(BotWork().after(thinks("가".repeat(9_000))).thought!!.text.length).isAtMost(4_000)
    }

    @Test
    fun `what was done is counted by kind, the most frequent first`() {
        val done = listOf("read_file", "terminal", "search_files", "web_search", "read_file", "my_plugin").foldIndexed(BotWork()) { i, work, name -> work.after(tool("$i", name, running = false)) }
        assertThat(done.tally().first()).isEqualTo(ToolKind.READ to 3)
        assertThat(done.after(tool("9", "read_file")).tally().first()).isEqualTo(ToolKind.READ to 3)
        assertThat(ToolUse("1", "my_plugin").told).isEqualTo("my plugin")
        assertThat(ToolUse("1", "read_file").told).isNull()
    }

    @Test
    fun `of a long thought the last thing said is shown`() {
        assertThat(BotWork.lastSaid("**Looking at the theme**\n\nThe generator writes CSS. Now I check where it is injected")).isEqualTo("Now I check where it is injected")
        assertThat(BotWork.lastSaid("구조를 먼저 확인하는 게 좋겠다. 그리고")).isEqualTo("구조를 먼저 확인하는 게 좋겠다. 그리고")
        assertThat(BotWork.lastSaid("")).isEmpty()
        assertThat(BotWork.lastSaid("version 1.2.3 of a.ts is what we have here")).isEqualTo("version 1.2.3 of a.ts is what we have here")
    }

    @Test
    fun `an answer that is over has nothing going on`() {
        val work = BotWork(tidying = true).after(tool("1", "terminal")).after(tool("", "patch")).after(thinks("음")).ended()
        assertThat(workLabel(work)).isNull()
        assertThat(work.steps).containsExactly(ToolUse("1", "terminal", running = false), Thought("음", open = false)).inOrder()
    }
}
