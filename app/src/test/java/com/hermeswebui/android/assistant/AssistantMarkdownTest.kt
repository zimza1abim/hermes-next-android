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
    fun `the web addresses in what a person wrote are short links and the rest stays as it is`() {
        val opened = mutableListOf<String>()
        val url = "https://github.com/someone/some-workflow/blob/master/README.en.md"
        val written = AssistantMarkdown.written("**이거** 봐: $url, 그리고 https://a.com/x.") { opened += it }
        assertThat(written.text).isEqualTo("**이거** 봐: github.com/…/README.en.md, 그리고 a.com/x.")
        val links = written.getLinkAnnotations(0, written.length).map { it.item as androidx.compose.ui.text.LinkAnnotation.Url }
        assertThat(links.map { it.url }).containsExactly(url, "https://a.com/x").inOrder()
        links.first().let { it.linkInteractionListener!!.onClick(it) }
        assertThat(opened).containsExactly(url)
        assertThat(AssistantMarkdown.written("javascript:alert(1) https:// 그냥 글") {}.getLinkAnnotations(0, 5)).isEmpty()
    }

    @Test
    fun `a long address says where it leads and what is there`() {
        assertThat(AssistantMarkdown.shortUrl("https://www.example.com/docs/")).isEqualTo("example.com/docs")
        assertThat(AssistantMarkdown.shortUrl("https://example.com/docs/guide/skills/optional/page-one?utm_source=aaaaaaaa")).isEqualTo("example.com/…/page-one")
        assertThat(AssistantMarkdown.shortUrl("https://example.com/" + "a".repeat(60))).isEqualTo("example.com/" + "a".repeat(28) + "…")
        assertThat(AssistantMarkdown.shortUrl("https://example.com/?q=" + "a".repeat(60))).isEqualTo("example.com/…")
    }

    private fun drawn(line: String): String = AssistantMarkdown.inlineText(line) { _, _ -> }.let { a ->
        a.text + a.spanStyles.joinToString("") { span ->
            val look = listOfNotNull("B".takeIf { span.item.fontWeight != null }, "I".takeIf { span.item.fontStyle != null }, "S".takeIf { span.item.textDecoration != null }).joinToString("")
            if (look.isEmpty()) "" else " $look:" + a.text.substring(span.start, span.end)
        } + a.getLinkAnnotations(0, a.length).joinToString("") { " <" + (it.item as androidx.compose.ui.text.LinkAnnotation.Url).url + ">" }
    }

    @Test
    fun `marks inside a line become what they mean`() {
        mapOf(
            "*기울임* 과 _밑줄_" to "기울임 과 밑줄 I:기울임 I:밑줄", "이것은*강조*예요" to "이것은강조예요 I:강조", "***둘 다***" to "둘 다 BI:둘 다", "**굵게 *안* 끝**" to "굵게 안 끝 B:굵게 안 끝 I:안",
            "__굵게__ ~~취소~~" to "굵게 취소 B:굵게 S:취소", "\\*별\\*" to "*별*", "<https://a.com>" to "https://a.com <https://a.com>", "[글](https://a.com \"제목\")" to "글 <https://a.com>",
            "[위키](https://en.wikipedia.org/wiki/A_(b)) 끝" to "위키 끝 <https://en.wikipedia.org/wiki/A_(b)>", "(https://a.com/x)" to "(https://a.com/x) <https://a.com/x>", "https://a.com/x_(y)." to "https://a.com/x_(y). <https://a.com/x_(y)>",
        ).forEach { (line, want) -> assertThat(drawn(line)).isEqualTo(want) }
    }

    @Test
    fun `sums, names and paths keep their marks`() {
        listOf("5*3*2", "2 * 3 * 4", "snake_case_name", "__init__.py 와 __main__", "*.kt 와 *.java", "a_b 와 c_d", "가격은 \$5 와 \$6", "x**2", "한글_이름_파일").forEach { assertThat(drawn(it)).isEqualTo(it) }
        assertThat(drawn("`*a* ~~b~~ <br>`")).isEqualTo("*a* ~~b~~ <br>")
    }

    @Test
    fun `lists, tasks, tables and code are read as they are commonly written`() {
        fun items(text: String) = (AssistantMarkdown.parse(text).single() as AssistantMarkdown.Block.Items).items
        assertThat(items("- [ ] 할 일\n- [x] 한 일\n+ 그냥").map { it.text to it.done }).containsExactly("할 일" to false, "한 일" to true, "그냥" to null).inOrder()
        assertThat(AssistantMarkdown.parse("1. 하나\n   ```sh\n   ls\n     -la\n   ```\n2. 둘")).containsExactly(
            AssistantMarkdown.Block.Items(listOf(AssistantMarkdown.Block.Item(0, "1.", "하나"))), AssistantMarkdown.Block.Fence(AssistantMarkdown.Code("sh", "ls\n  -la")),
            AssistantMarkdown.Block.Items(listOf(AssistantMarkdown.Block.Item(0, "2.", "둘"))),
        ).inOrder()
        assertThat(AssistantMarkdown.parse("~~~\n```\n~~~")).containsExactly(AssistantMarkdown.Block.Fence(AssistantMarkdown.Code("", "```")))
        assertThat(AssistantMarkdown.parse("a | b\n---|---\nx \\| y | `p|q`")).containsExactly(AssistantMarkdown.Block.Table(listOf(listOf("a", "b"), listOf("x | y", "`p|q`"))))
        assertThat(AssistantMarkdown.parse("제목\n===\n## 둘째 ##\n문장\n---")).containsExactly(AssistantMarkdown.Block.Heading(1, "제목"), AssistantMarkdown.Block.Heading(2, "둘째"), AssistantMarkdown.Block.Paragraph("문장"), AssistantMarkdown.Block.Rule).inOrder()
        assertThat(AssistantMarkdown.parse("> 하나\n> > 둘")).containsExactly(AssistantMarkdown.Block.Quote("하나\n> 둘"))
    }

    @Test
    fun `HTML and marks for a messenger do not show`() {
        assertThat(AssistantMarkdown.parse("줄<br>바꿈 &amp; `<br>`")).containsExactly(AssistantMarkdown.Block.Paragraph("줄\n바꿈 & `<br>`"))
        assertThat(AssistantMarkdown.parse("<details><summary>더보기</summary>\n내용\n</details>")).containsExactly(AssistantMarkdown.Block.Paragraph("더보기\n내용"))
        assertThat(AssistantMarkdown.parse("[[audio_as_voice]] 안녕")).containsExactly(AssistantMarkdown.Block.Paragraph("안녕"))
        assertThat(AssistantMarkdown.parse("a < b, List<String>")).containsExactly(AssistantMarkdown.Block.Paragraph("a < b, List<String>"))
        assertThat(AssistantMarkdown.plain("- [x] *한* 일 ~~취소~~ <br>끝")).isEqualTo("한 일 취소 끝")
    }

    @Test
    fun `an answer in parts is read as it is whole, also with code in a list or between tildes`() {
        val whole = "1. 하나\n   ```sh\n   ls\n\n   pwd\n   ```\n\n2. 둘\n\n~~~\n```\n\nx\n~~~\n\n끝"
        val growing = AssistantMarkdown.IncrementalParser()
        for (end in 1..whole.length) assertThat(growing.parse(whole.take(end))).isEqualTo(AssistantMarkdown.parse(whole.take(end)))
    }

    @Test
    fun `a formula is told from a price and from a name of the shell`() {
        fun words(line: String) = AssistantMarkdown.inlineText(line) { _, _ -> }.text
        mapOf(
            "값은 \$x^2\$이에요" to "값은 x2이에요", "\$E = mc^2\$ 그리고 \$a+b\$" to "E = mc2 그리고 a + b", "\\(x_1\\) 와 \$\$y\$\$" to "x1 와 y", "**값 \$n\$**" to "값 n", "\$4\\in A\$" to "4 ∈ A", "\$속도 = \\frac{거리}{시간}\$" to "속도 = 거리/시간",
        ).forEach { (line, want) -> assertThat(words(line)).isEqualTo(want) }
        listOf("\$5 와 \$6", "\$5, \$10 그리고 \$20", "\$5-\$10", "\$5~\$10", "US\$ 1,200 과 R\$ 9", "\$HOME 과 \$PATH", "\$HOME/\$USER", "\$A_KEY:\$B_KEY", "5\$ and 10\$", "\$사과\$").forEach { assertThat(words(it)).isEqualTo(it) }
        assertThat(words("\\\$5 와 `\$x\$`")).isEqualTo("\$5 와 \$x\$")
    }

    @Test
    fun `a fraction in a sentence has a place of its own and can be read aloud`() {
        val text = AssistantMarkdown.inlineText("답은 \$x = \\frac{a}{b} + 1\$ 이다")
        assertThat(text.text).isEqualTo("답은 x = a/b + 1 이다")
        assertThat(text.getStringAnnotations(AssistantMarkdown.FORMULA_TAG, 0, text.length).map { text.text.substring(it.start, it.end) }).containsExactly("a/b")
    }

    @Test
    fun `a formula on lines of its own is a block, wherever it stands`() {
        fun formula(tex: String) = AssistantMarkdown.Block.Formula(tex)
        fun words(text: String) = AssistantMarkdown.Block.Paragraph(text)
        assertThat(AssistantMarkdown.parse("식:\n\$\$\nx^2\n\$\$\n끝")).containsExactly(words("식:"), formula("x^2"), words("끝")).inOrder()
        assertThat(AssistantMarkdown.parse("\$\$x^2\$\$.\n\\[\ny\n\\]\n\\[z\\]")).containsExactly(formula("x^2."), formula("y"), formula("z")).inOrder()
        assertThat(AssistantMarkdown.parse("\$\$\\begin{aligned}\na &= b \\\\\n- c\n\\end{aligned}\$\$")).containsExactly(formula("\\begin{aligned}\na &= b \\\\\n- c\n\\end{aligned}"))
        assertThat(AssistantMarkdown.parse("```math\nx\n```")).containsExactly(formula("x"))
        assertThat(AssistantMarkdown.parse("1. 하나\n   \$\$\n   x\n   \$\$\n2. 둘").map { it::class.simpleName }).containsExactly("Items", "Formula", "Items").inOrder()
        assertThat(AssistantMarkdown.parse("\$\$x\$\$ 라고 하자")).containsExactly(words("\$\$x\$\$ 라고 하자"))
        // One that is still being written, and signs that only look like the start of one.
        assertThat(AssistantMarkdown.parse("\$\$\n\\frac{a}")).containsExactly(formula("\\frac{a}"))
        assertThat(AssistantMarkdown.parse("\$\$ 대박\n\n다음")).containsExactly(words("\$\$ 대박"), words("다음")).inOrder()
    }

    @Test
    fun `an answer with formulas, notes and callouts is read the same as it grows`() {
        val whole = "식\n\n\$\$\na\n\n= b\n\$\$\n\n뒤[^1]\n\n> [!TIP]\n> 말\n\n\$\$\n\n```\n\$\$\n\nx\n```\n\n\\[\nc\n\\]\n\n[^1]: 각주\n  이어서\n\n끝"
        val growing = AssistantMarkdown.IncrementalParser()
        for (end in 1..whole.length) assertThat(growing.parse(whole.take(end))).isEqualTo(AssistantMarkdown.parse(whole.take(end)))
    }

    @Test
    fun `a note is a small number that leads to its words`() {
        val text = AssistantMarkdown.prepared("하나[^b] 둘[^a] 셋[^b] `[^a]`\n\n[^a]: 에이\n[^b]: 비\n  더")
        assertThat(text).isEqualTo("하나[^1] 둘[^2] 셋[^1] `[^a]`\n\n[^2]: 에이\n[^1]: 비\n  더")
        assertThat(AssistantMarkdown.parse(text).drop(1)).containsExactly(AssistantMarkdown.Block.Note("2", "에이"), AssistantMarkdown.Block.Note("1", "비\n더")).inOrder()
        assertThat(drawn("하나[^1]")).isEqualTo("하나1 <#note:1>")
        assertThat(AssistantMarkdown.prepared("정규식 [^a-z] 는 그대로")).isEqualTo("정규식 [^a-z] 는 그대로")
    }

    @Test
    fun `a link named at the end is put in its place, an address nothing names stays`() {
        assertThat(AssistantMarkdown.prepared("[글][1] 과 [2], `[1]`\n\n[1]: https://a.com \"제목\"\n[2]: <https://b.com>\n[3]: https://c.com"))
            .isEqualTo("[글](https://a.com) 과 [2](https://b.com), `[1]`\n\n[3]: https://c.com")
        assertThat(AssistantMarkdown.prepared("```\n[a]\n[a]: https://a.com\n```")).isEqualTo("```\n[a]\n[a]: https://a.com\n```")
        assertThat(drawn("www.a.com/x, 봐")).isEqualTo("www.a.com/x, 봐 <https://www.a.com/x>")
    }

    @Test
    fun `a callout has its kind, and a quote is Markdown of its own`() {
        assertThat(AssistantMarkdown.parse("> [!WARNING]\n> - 하나\n> - 둘")).containsExactly(AssistantMarkdown.Block.Quote("- 하나\n- 둘", "warning"))
        assertThat(AssistantMarkdown.parse("> [!note] 바로")).containsExactly(AssistantMarkdown.Block.Quote("바로", "note"))
        assertThat(AssistantMarkdown.parse("> 그냥")).containsExactly(AssistantMarkdown.Block.Quote("그냥"))
    }

    @Test
    fun `a thought that slipped into an answer and a search tool's marks are left out`() {
        assertThat(AssistantMarkdown.prepared("<think>\n속마음\n</think>\n\n답")).isEqualTo("답")
        assertThat(AssistantMarkdown.prepared("답\n<thinking>아직 쓰는 중")).isEqualTo("답\n")
        assertThat(AssistantMarkdown.prepared("`<think>` 태그는 이렇게 쓴다")).isEqualTo("`<think>` 태그는 이렇게 쓴다")
        assertThat(AssistantMarkdown.prepared("```\n<think>\nx\n</think>\n```")).isEqualTo("```\n<think>\nx\n</think>\n```")
        assertThat(AssistantMarkdown.prepared("맞아\uE200cite\uE202turn0search1\uE201.")).isEqualTo("맞아.")
    }

    @Test
    fun `a list and an alert get formulas and notes in plain signs`() {
        assertThat(AssistantMarkdown.plain("답은 \$x^2\$[^1]\n\$\$\n\\frac{a}{b}\n\$\$ 가격 \$5 와 \$6")).isEqualTo("답은 x² a/b 가격 \$5 와 \$6")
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

    @Test
    fun `an answer for another app reads well without Markdown and keeps its addresses`() {
        val answer = """
            ## 정리
            **베란다 태양광**은 [서울시](https://seoul.example/solar) 지원을 받아요.

            - 값: `60만 원`
              - 설치비 포함
            - [x] 신청
            1. 먼저 *확인*

            ---
            | 이름 | 값 |
            |---|---:|
            | 가 | 1 |
            ```kotlin
            val a = b * c // - 그대로 **둔다**
            ```
            https://a.example/b
            ![그림](/Users/me/secret.png)
        """.trimIndent()
        assertThat(AssistantMarkdown.shared(answer)).isEqualTo(
            """
            정리
            베란다 태양광은 서울시 (https://seoul.example/solar) 지원을 받아요.

            • 값: 60만 원
              • 설치비 포함
            • 신청
            1. 먼저 확인

            이름 | 값
            가 | 1
            val a = b * c // - 그대로 **둔다**
            https://a.example/b
            """.trimIndent()
        )
        assertThat(AssistantMarkdown.shared("그냥 한 줄")).isEqualTo("그냥 한 줄")
    }

    @Test
    fun `code in an answer for another app is left as it is`() {
        assertThat(AssistantMarkdown.shared("숫자만 남겨요 `[^0-9]+` - `a*b*c` 와 `**kwargs`\n```sh\nsed 's/[^0-9]//g' \$A # \$B\n\n\n- x\n```")).isEqualTo("숫자만 남겨요 [^0-9]+ - a*b*c 와 **kwargs\nsed 's/[^0-9]//g' \$A # \$B\n\n- x")
        // A sign that stands alone is no code.
        assertThat(AssistantMarkdown.shared("작은따옴표 ` 하나와 **굵게**")).isEqualTo("작은따옴표 ` 하나와 굵게")
    }

    @Test
    fun `notes, callouts, quotes and formulas in an answer for another app can be read`() {
        assertThat(AssistantMarkdown.shared("물은 끓어요[^a].\n\n[^a]: 교과서 3쪽")).isEqualTo("물은 끓어요[1].\n\n[1]: 교과서 3쪽")
        assertThat(AssistantMarkdown.shared("> [!NOTE] 먼저 읽어요\n> 인용")).isEqualTo("먼저 읽어요\n인용")
        assertThat(AssistantMarkdown.shared("값은 \\$5 이고 [문서](/Users/me/a.md)를 봐요")).isEqualTo("값은 $5 이고 문서를 봐요")
        assertThat(AssistantMarkdown.shared("$$\nx^2\n$$")).doesNotContain("$")
    }
}
