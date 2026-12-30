package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AssistantMarkdownTest {
    @Test
    fun `an answer splits into paragraphs and a code fence stays whole`() {
        val text = "first line\nsecond line\n\n```\ncode\n\nmore code\n```\n\nlast"
        assertThat(AssistantMarkdown.blocks(text)).containsExactly(
            "first line\nsecond line", "```\ncode\n\nmore code\n```", "last",
        ).inOrder()
        assertThat(AssistantMarkdown.blocks("  \n\n")).isEmpty()
        // A fence still open while the answer streams keeps what follows in the same block.
        assertThat(AssistantMarkdown.blocks("```\na\n\nb")).containsExactly("```\na\n\nb")
    }

    @Test
    fun `only web addresses become links`() {
        assertThat(AssistantMarkdown.links("See [docs](https://example.com/a) and https://example.org/b."))
            .containsExactly("https://example.com/a", "https://example.org/b").inOrder()
        assertThat(AssistantMarkdown.links("[run](intent://evil) javascript:alert(1) file:///sdcard/x")).isEmpty()
    }

    @Test
    fun `an answer parses into headings, lists, quotes, tables, rules and fences without blank lines between them`() {
        val blocks = AssistantMarkdown.parse(
            "## Plan\nfirst line\nsecond line\n- one\n  - nested\n    more\n1. step\n> quoted\n> again\n---\n| a | b |\n|---|:-:|\n| 1 | 2 |\n```kotlin\nval x = 1\n\nprintln(x)\n```\nend\n```py\nopen"
        )
        assertThat(blocks).containsExactly(
            AssistantMarkdown.Block.Heading(2, "Plan"),
            AssistantMarkdown.Block.Paragraph("first line\nsecond line"),
            AssistantMarkdown.Block.Items(listOf(AssistantMarkdown.Block.Item(0, null, "one"), AssistantMarkdown.Block.Item(1, null, "nested\nmore"), AssistantMarkdown.Block.Item(0, "1.", "step"))),
            AssistantMarkdown.Block.Quote("quoted\nagain"),
            AssistantMarkdown.Block.Rule,
            AssistantMarkdown.Block.Table(listOf(listOf("a", "b"), listOf("1", "2"))),
            AssistantMarkdown.Block.Fence(AssistantMarkdown.Code("kotlin", "val x = 1\n\nprintln(x)")),
            AssistantMarkdown.Block.Paragraph("end"),
            AssistantMarkdown.Block.Fence(AssistantMarkdown.Code("py", "open")),
        ).inOrder()
    }

    @Test
    fun `code is tinted by token kind and its text is unchanged`() {
        fun tag(name: String) = androidx.compose.ui.text.SpanStyle(fontFeatureSettings = name)
        val code = "val n = 42 // count\nprint(\"val\")"
        val tinted = AssistantMarkdown.highlight(code, tag("c"), tag("s"), tag("n"), tag("k"))
        assertThat(tinted.text).isEqualTo(code)
        assertThat(tinted.spanStyles.map { it.item.fontFeatureSettings to code.substring(it.start, it.end) })
            .containsExactly("k" to "val", "n" to "42", "c" to "// count", "s" to "\"val\"").inOrder()
    }

    @Test
    fun `mismatchHost detects disguised domains and ignores matching or plain labels`() {
        assertThat(AssistantMarkdown.mismatchHost("https://safe.example.com", "https://evil.example.net/phish"))
            .isEqualTo("evil.example.net")
        assertThat(AssistantMarkdown.mismatchHost("safe.example.com/login", "https://evil.example.net"))
            .isEqualTo("evil.example.net")
        assertThat(AssistantMarkdown.mismatchHost("www.example.com", "https://example.com/docs"))
            .isNull()
        assertThat(AssistantMarkdown.mismatchHost("Read documentation", "https://example.com/docs"))
            .isNull()
    }

    @Test
    fun `isSafeWebUrl accepts valid http or https and rejects malformed or non-web urls`() {
        assertThat(AssistantMarkdown.isSafeWebUrl("https://example.com/path")).isTrue()
        assertThat(AssistantMarkdown.isSafeWebUrl("http://example.org")).isTrue()
        assertThat(AssistantMarkdown.isSafeWebUrl("javascript:alert(1)")).isFalse()
        assertThat(AssistantMarkdown.isSafeWebUrl("https://")).isFalse()
        assertThat(AssistantMarkdown.isSafeWebUrl("not a url")).isFalse()
    }

    @Test
    fun `a link to a file is one only where it can be fetched`() {
        listOf("[보고서](/tmp/a.pdf)", "[보고서](~/a.7z)", "[보고서](file:///tmp/a)", "[보고서](#media:%2Ftmp%2Fa.css)").forEach { text ->
            val asked = AssistantMarkdown.inlineText(text) { _, _ -> }
            assertThat(asked.text).isEqualTo("보고서")
            assertThat(asked.getLinkAnnotations(0, asked.length)).hasSize(1)
            val plain = AssistantMarkdown.inlineText(text)
            assertThat(plain.text).isEqualTo("보고서")
            assertThat(plain.getLinkAnnotations(0, plain.length)).isEmpty()
        }
        val script = AssistantMarkdown.inlineText("[x](javascript:alert(1))") { _, _ -> }
        assertThat(script.getLinkAnnotations(0, script.length)).isEmpty()
    }

    @Test
    fun `inlineText attaches link listener when provided`() {
        var clicked: Pair<String, String>? = null
        val styled = AssistantMarkdown.inlineText("[docs](https://example.com/a)") { label, url ->
            clicked = label to url
        }
        val annotations = styled.getLinkAnnotations(0, styled.length)
        assertThat(annotations).hasSize(1)
        val link = annotations.single().item as androidx.compose.ui.text.LinkAnnotation.Url
        assertThat(link.linkInteractionListener).isNotNull()
        link.linkInteractionListener!!.onClick(link)
        assertThat(clicked).isEqualTo("docs" to "https://example.com/a")
    }

    @Test
    fun `IncrementalParser matches full parse at every streaming prefix and on text replacement`() {
        val doc = """
            ## Title

            First paragraph line 1
            line 2

            - item a
            - item b

            ```kotlin
            fun hello() {
                // blank line inside fence must not split

                println("hi")
            }
            ```

            > quoted text

            | col1 | col2 |
            |---|---|
            | v1 | v2 |

            Final line
        """.trimIndent()

        val incremental = AssistantMarkdown.IncrementalParser()
        for (len in 0..doc.length) {
            val prefix = doc.substring(0, len)
            assertThat(incremental.parse(prefix)).isEqualTo(AssistantMarkdown.parse(prefix))
        }
        // Replacing with an unrelated final string resets cleanly and still matches full parse.
        val replaced = "Different final answer\n\nSecond paragraph"
        assertThat(incremental.parse(replaced)).isEqualTo(AssistantMarkdown.parse(replaced))
    }

    @Test
    fun `code inside bold text is code and not backticks`() {
        val text = AssistantMarkdown.inlineText("**`tui_gateway` WebSocket 경로**를 타")
        assertThat(text.text).isEqualTo("tui_gateway WebSocket 경로를 타")
        val code = text.getStringAnnotations(AssistantMarkdown.CODE_TAG, 0, text.length).single()
        assertThat(text.text.substring(code.start, code.end)).isEqualTo("tui_gateway")
    }
}
