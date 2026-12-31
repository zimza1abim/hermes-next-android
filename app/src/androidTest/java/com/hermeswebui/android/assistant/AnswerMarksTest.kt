package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.junit.Rule
import org.junit.Test

/** What a bot is told this app draws is drawn: formulas, callouts, notes. All made up; there is no server. */
class AnswerMarksTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(answer: String) {
        val chats = MadeUpChats(MadeUpChats.OPEN.copy(history = listOf(HistoryRow(HistoryRole.ASSISTANT, answer)))).apply { pane = Pane.CHAT }
        compose.setContent { chats.Screen() }
        compose.waitForIdle()
    }

    @Test
    fun aFormulaIsDrawnOnItsOwnLinesAndInASentence() {
        show("근의 공식:\n\n\$\$\nx = \\frac{-b}{2a}\n\$\$\n\n절반은 \$\\frac{1}{2}\$ 이다")
        val block = compose.onNodeWithContentDescription("x = (−b)/2a").assertIsDisplayed().fetchSemanticsNode().size
        val inside = compose.onNodeWithContentDescription("1/2").assertIsDisplayed().fetchSemanticsNode().size
        // A fraction is higher than a line of text, and the line makes room for it.
        assertThat(block.height).isGreaterThan(inside.height)
        assertThat(inside.width).isGreaterThan(0)
        compose.onNodeWithText("frac", substring = true).assertDoesNotExist()
    }

    /** Android reads patterns more strictly than the machine the other tests run on, and some signs in them otherwise. */
    @Test
    fun marksAreReadOnThePhoneAsTheyAreElsewhere() {
        mapOf(
            "이것은*강조*예요 __굵게__ ~~취소~~" to "이것은강조예요 굵게 취소", "5*3*2 snake_case_name __init__" to "5*3*2 snake_case_name __init__", "\$x^2\$는 \$5 와 \$6" to "x2는 \$5 와 \$6",
            "[위키](https://en.wikipedia.org/wiki/A_(b)) 끝" to "위키 끝", "\$속도 = \\frac{거리}{시간}\$" to "속도 = 거리/시간", "한글_이름_파일 \\*별\\*" to "한글_이름_파일 *별*",
        ).forEach { (line, want) -> assertThat(AssistantMarkdown.inlineText(line) { _, _ -> }.text).isEqualTo(want) }
        assertThat(AssistantMarkdown.prepared("<think>\n속\n</think>\n답[^a] [글][1]\uE200cite\uE202turn0search1\uE201\n\n[1]: https://a.com\n[^a]: 말")).isEqualTo("답[^1] [글](https://a.com)\n\n[^1]: 말")
        assertThat(AssistantMarkdown.plain("- [x] *한* 일 \$x^2\$ <br>끝")).isEqualTo("한 일 x² 끝")
        assertThat(AssistantMedia.extract("봐\n::preview{file=\"a.html\"}\nMEDIA:/tmp/보고서.pdf").files).containsExactly("a.html", "/tmp/보고서.pdf")
        assertThat(FileRefs.shown("봐 @url:`https://a.com/x`\n\n--- Attached Context ---\n\n🌐 @url:`https://a.com/x` (3 tokens)\n본문")).isEqualTo("봐 https://a.com/x")
    }

    @Test
    fun aCalloutHasItsNameAndANoteItsNumber() {
        show("> [!WARNING]\n> 조심해\n\n본문[^1]\n\n[^1]: 각주의 말")
        compose.onNodeWithText(compose.activity.getString(R.string.callout_warning)).assertIsDisplayed()
        compose.onNodeWithText("조심해").assertIsDisplayed()
        compose.onNodeWithText("본문1").assertIsDisplayed()
        compose.onNodeWithText("각주의 말").assertIsDisplayed()
        listOf("[!", "[^").forEach { compose.onNodeWithText(it, substring = true).assertDoesNotExist() }
    }
}
