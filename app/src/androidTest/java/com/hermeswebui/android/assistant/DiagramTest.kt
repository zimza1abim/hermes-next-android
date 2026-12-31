package com.hermeswebui.android.assistant

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Rule
import org.junit.Test

/** Diagrams bots write as text are drawn, by the real program in a real web view. All made up; there is no server. */
class DiagramTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int) = compose.activity.getString(id)

    private fun show(answer: String) {
        val chats = MadeUpChats(MadeUpChats.OPEN.copy(history = listOf(HistoryRow(HistoryRole.ASSISTANT, answer)))).apply { pane = Pane.CHAT }
        compose.setContent { chats.Screen() }
    }

    private fun drawn(kind: String, code: String): Diagrams.Drawing? {
        var result: Diagrams.Drawing? = null
        val over = CountDownLatch(1)
        val look = Diagrams.Look(mapOf("--pele-bg" to "#f0f0ee", "--pele-fg" to "#111111"), 300, 2f)
        compose.runOnUiThread { Diagrams.draw(compose.activity, kind, code, look) { result = it; over.countDown() } }
        assertThat(over.await(20, TimeUnit.SECONDS)).isTrue()
        return result
    }

    /** How many different colours a picture has: a blank one has one. */
    private fun colours(drawing: Diagrams.Drawing): Int {
        val bitmap = drawing.image.asAndroidBitmap()
        return (0 until bitmap.width step 3).flatMap { x -> (0 until bitmap.height step 3).map { y -> bitmap.getPixel(x, y) } }.distinct().size
    }

    @Test
    fun aDiagramIsDrawnAndItsTextIsATapAway() {
        show("이렇게 돼요.\n\n```mermaid\ngraph TD\n  주문 --> 결제\n  결제 --> 배송\n```")
        compose.waitUntil(20_000) { compose.onAllNodesWithContentDescription(text(R.string.diagram)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("graph TD", substring = true).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.diagram_show_text)).performClick()
        compose.onNodeWithText("graph TD", substring = true).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.diagram_show)).performClick()
        compose.onNodeWithContentDescription(text(R.string.diagram)).assertIsDisplayed()
    }

    @Test
    fun whatIsNoDiagramStaysCode() {
        show("```mermaid\ngraph TD\n  주문 -->\n```")
        compose.waitUntil(20_000) { compose.onAllNodesWithText("주문 -->", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(text(R.string.diagram)).assertDoesNotExist()
    }

    @Test
    fun manyKindsAreDrawnAndNoneIsBlank() {
        listOf(
            "flowchart LR\n  A[시작] -->|예| B{판단} --> C((끝))", "sequenceDiagram\n  사용자->>서버: 요청\n  서버-->>사용자: 답", "pie title 비율\n  \"가\" : 40\n  \"나\" : 60",
            "gantt\n  title 일정\n  dateFormat YYYY-MM-DD\n  section 하나\n  설계 :a1, 2026-01-01, 5d", "classDiagram\n  Animal <|-- Dog", "stateDiagram-v2\n  [*] --> 켜짐\n  켜짐 --> [*]", "mindmap\n  root((뿌리))\n    가지",
        ).forEach { code -> drawn("mermaid", code).let { assertThat(it).isNotNull(); assertThat(colours(it!!)).isGreaterThan(3); assertThat(it.width).isGreaterThan(30f) } }
        assertThat(colours(drawn("svg", "<svg viewBox=\"0 0 40 40\" width=\"40\" height=\"40\"><circle cx=\"20\" cy=\"20\" r=\"15\" fill=\"red\"/></svg>")!!)).isGreaterThan(1)
    }

    @Test
    fun aDiagramThatTriesToRunSomethingOnlyShowsItsWords() {
        // Were any of this run, the page would be gone or changed, and nothing could be drawn after it.
        drawn("mermaid", "graph TD\n  A[\"</script><script>draw=null;app=null</script><img src=x onerror=draw=null>\"] --> B\n  click A \"javascript:draw=null\"")
        drawn("svg", "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"parent.draw=null\"><script>parent.draw=null</script></svg>")
        drawn("mermaid", "\"); draw=null; (\"")
        drawn("mermaid", "\u2028\"+(draw=null)+\"\\")
        assertThat(drawn("mermaid", "graph TD\n  C --> D")).isNotNull()
    }
}
