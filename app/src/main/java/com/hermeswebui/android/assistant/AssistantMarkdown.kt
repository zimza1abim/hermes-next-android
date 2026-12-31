package com.hermeswebui.android.assistant

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withAnnotation
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp

/**
 * The little Markdown an answer needs in a small panel: bold, inline code, headings, bullets, code
 * fences and links. An answer is split into paragraph blocks so that, while it streams, only the last
 * block is laid out again.
 */
internal object AssistantMarkdown {
    private val HEADING = Regex("^#{1,6}\\s+")
    private val BULLET = Regex("^(\\s*)[-*+•]\\s+")
    private val NAME = Regex("[a-z0-9_]+")
    private val TASK = Regex("^\\[([ xX])]\\s+")
    private val FENCE = Regex("^\\s*(```|~~~)")
    private val QUOTE = Regex("^\\s*>\\s?")
    /** A quote in a quote is drawn as one. */
    private val QUOTE_MARKS = Regex("^(?:\\s*>)+\\s?")
    private val MARKS = Regex("\\*\\*|`|~~|^#{1,6}\\s+|^\\s*>\\s?|^\\s*[-*+]\\s+(?:\\[[ xX]]\\s+)?|(?<![A-Za-z0-9*])\\*(?=\\S)|(?<=\\S)\\*(?![A-Za-z0-9*])", RegexOption.MULTILINE)
    private val WHITESPACE = Regex("\\s+")

    /** [text] on one line with its Markdown marks removed, for a list preview. */
    fun plain(text: String): String = MARKS.replace(tidied(text), "").replace(WHITESPACE, " ").trim()

    /** [text] with its marks removed and its lines kept, where nothing can draw them. */
    fun unmarked(text: String): String = MARKS.replace(LINK_TEXT.replace(text, "$1"), "").trim()

    private val LINK_TEXT = Regex("!?\\[([^\\]\\n]+)]\\([^)\\s]+\\)")

    /** Line breaks and folds written as HTML, and marks meant for a messenger: no page is drawn here, so they become what they mean. */
    private val BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val HTML = Regex("</?(?:details|summary|p|div|span|center|sub|sup|u|kbd|b|strong|i|em)(?:\\s[^<>]*)?>", RegexOption.IGNORE_CASE)
    private val DIRECTIVE = Regex("\\[\\[(?:audio_as_voice|as_document|reply_to(?:_current|:[^\\]\\n]*)?)]]\\s?")
    private val ENTITY = Regex("&(?:amp|lt|gt|quot|nbsp|#39|apos);")
    private val ENTITIES = mapOf("&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&nbsp;" to " ", "&#39;" to "'", "&apos;" to "'")

    /** One line outside code with those marks gone; what stands in inline code stays. */
    private fun tidied(line: String): String {
        if ('<' !in line && '&' !in line && "[[" !in line) return line
        var code = false
        // The parts between backticks are, in turn, words and code.
        return line.split('`').joinToString("`") { part ->
            (if (code) part else ENTITY.replace(HTML.replace(DIRECTIVE.replace(BREAK.replace(part, "\n"), ""), "")) { ENTITIES.getValue(it.value) }).also { code = !code }
        }
    }

    /**
     * An escaped mark, bold (also in italics), inline code, a Markdown link to the web or to a file of the Hermes
     * machine, a bare web address, italics, struck-out words, or a formula, which is shown as it is written.
     */
    private val INLINE = Regex(
        "\\\\([\\\\`*_{}\\[\\]()#+.!|~>-])" + // 1
            // 2, 3; then 4: `5*3*2` is a sum. Latin letters are named: what `\\w` is differs between Android and the JVM.
            "|(\\*{2,3})(?=\\S)(.+?)(?<=\\S)\\2|(?<![A-Za-z0-9*])\\*(?=[^\\s*])([^*]+?)(?<=[^\\s*])\\*(?![A-Za-z0-9*])" +
            "|(?<![\\p{L}\\p{N}_])(_{1,3})(?=\\S)(.+?)(?<=\\S)\\5(?![A-Za-z0-9_])" + // 5, 6
            "|`([^`]+)`" + // 7
            "|\\[([^\\]]+)]\\(<?((?:https?://|#media:|file://|~?/)(?:[^()\\s<>]|\\([^()\\s]*\\))+)>?(?:\\s+(?:\"[^\"]*\"|'[^']*'))?\\)" + // 8 label, 9 address
            "|<?(https?://[^\\s<>\"']+)>?" + // 10
            "|~~(?=\\S)(.+?)(?<=\\S)~~" + // 11
            "|\\$\\$(.+?)\\$\\$|\\\\\\((.+?)\\\\\\)|\\\\\\[(.+?)\\\\]", // 12, 13, 14
    )
    private val TRAILING = charArrayOf('.', ',', ')', ';', ':', '!', '?', '。')

    /** Paragraphs, split on blank lines; a code fence stays one block whatever it contains. */
    fun blocks(text: String): List<String> {
        val blocks = mutableListOf<String>()
        val current = StringBuilder()
        var fence: String? = null
        fun flush() {
            if (current.isNotBlank()) blocks += current.toString().trimEnd('\n')
            current.setLength(0)
        }
        text.lineSequence().forEach { line ->
            fence = fenceAfter(line, fence)
            if (line.isBlank() && fence == null) flush() else current.append(line).append('\n')
        }
        flush()
        return blocks
    }

    /** The mark of the code block that is open after [line], given the one [open] before it. */
    private fun fenceAfter(line: String, open: String?): String? {
        val mark = FENCE.find(line)?.groupValues?.get(1) ?: return open
        return if (open == null) mark else open.takeIf { it != mark }
    }

    /** One piece of an answer, each drawn in its own way. */
    sealed interface Block {
        data class Heading(val level: Int, val text: String) : Block
        data class Paragraph(val text: String) : Block
        /** [marker] is the number of an ordered item ("3."), or null for a bullet. */
        data class Item(val depth: Int, val marker: String?, val text: String, /** Of a task: whether it is done. */ val done: Boolean? = null)
        data class Items(val items: List<Item>) : Block
        data class Quote(val text: String) : Block
        data class Fence(val code: Code) : Block
        /** The first row is the header. */
        data class Table(val rows: List<List<String>>) : Block
        data object Rule : Block
    }

    private val ORDERED = Regex("^(\\s*)(\\d{1,3})[.)]\\s+")
    private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
    private val TABLE_RULE = Regex("^\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")
    private val UNDERLINE = Regex("^\\s*={2,}\\s*$")

    /**
     * [text] as blocks, line by line: headings, lists, quotes, tables and rules need no blank line
     * around them, and an unfinished code fence (an answer still streaming) is a fence already.
     */
    fun parse(text: String): List<Block> {
        val out = mutableListOf<Block>()
        val lines = text.lines()
        val paragraph = StringBuilder()
        fun flush() {
            val words = paragraph.lines().joinToString("\n", transform = ::tidied).trim('\n')
            if (words.isNotBlank()) out += Block.Paragraph(words)
            paragraph.setLength(0)
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()
            when {
                FENCE.containsMatchIn(line) -> {
                    flush()
                    val mark = trimmed.take(3)
                    // One inside a list stands as far in as its first line.
                    val inset = line.length - trimmed.length
                    val body = mutableListOf<String>()
                    i++
                    while (i < lines.size && !lines[i].trimStart().startsWith(mark)) body += lines[i++].let { it.drop(minOf(inset, it.length - it.trimStart().length)) }
                    out += Block.Fence(Code(trimmed.drop(3).trim().take(24), body.joinToString("\n")))
                }
                line.isBlank() -> flush()
                // A double line under words makes them a heading; a single one there is mostly meant as a rule.
                paragraph.isNotBlank() && !paragraph.trimEnd().contains('\n') && UNDERLINE.matches(line) -> {
                    val title = paragraph.toString().trim()
                    paragraph.setLength(0)
                    out += Block.Heading(1, tidied(title))
                }
                HEADING.containsMatchIn(line) -> {
                    flush()
                    out += Block.Heading(trimmed.takeWhile { it == '#' }.length, tidied(trimmed.trimStart('#').trim().replace(Regex("\\s+#+$"), "")))
                }
                RULE.matches(line) -> {
                    flush()
                    out += Block.Rule
                }
                QUOTE.containsMatchIn(line) -> {
                    flush()
                    val quoted = mutableListOf<String>()
                    while (i < lines.size && QUOTE.containsMatchIn(lines[i])) quoted += tidied(QUOTE_MARKS.replaceFirst(lines[i++], ""))
                    i--
                    out += Block.Quote(quoted.joinToString("\n"))
                }
                '|' in line && i + 1 < lines.size && '|' in lines[i + 1] && TABLE_RULE.matches(lines[i + 1]) -> {
                    flush()
                    val rows = mutableListOf(cells(line))
                    i += 2
                    while (i < lines.size && '|' in lines[i] && lines[i].isNotBlank()) rows += cells(lines[i++])
                    i--
                    out += Block.Table(rows)
                }
                BULLET.containsMatchIn(line) || ORDERED.containsMatchIn(line) -> {
                    flush()
                    val items = mutableListOf<Block.Item>()
                    while (i < lines.size) {
                        val current = lines[i]
                        val bullet = BULLET.find(current)
                        val ordered = ORDERED.find(current)
                        when {
                            bullet != null -> items += item(bullet.groupValues[1].length / 2, null, current.substring(bullet.range.last + 1))
                            ordered != null -> items += item(ordered.groupValues[1].length / 2, ordered.groupValues[2] + ".", current.substring(ordered.range.last + 1))
                            // Code in an item is a block of its own; the list goes on after it.
                            FENCE.containsMatchIn(current) -> break
                            // An indented line continues the item above it.
                            current.isNotBlank() && current.startsWith("  ") && items.isNotEmpty() ->
                                items[items.lastIndex] = items.last().let { it.copy(text = it.text + "\n" + tidied(current.trim())) }
                            else -> break
                        }
                        i++
                    }
                    i--
                    out += Block.Items(items)
                }
                else -> paragraph.append(line).append('\n')
            }
            i++
        }
        flush()
        return out
    }

    /**
     * Caches already-completed prefix blocks across streaming updates so only the trailing block
     * after the last safe blank-line boundary (outside any open code fence) is reparsed.
     * Produces the exact same [Block] list as [parse].
     */
    internal class IncrementalParser {
        private var cachedPrefix = ""
        private var cachedBlocks: List<Block> = emptyList()
        private var lastText = ""
        private var lastResult: List<Block> = emptyList()

        fun parse(text: String): List<Block> {
            if (text == lastText) return lastResult
            if (!text.startsWith(cachedPrefix)) {
                cachedPrefix = ""
                cachedBlocks = emptyList()
            }
            val split = findSafeBoundary(text, cachedPrefix.length)
            if (split > cachedPrefix.length) {
                val newlySettled = text.substring(cachedPrefix.length, split)
                cachedBlocks = cachedBlocks + AssistantMarkdown.parse(newlySettled)
                cachedPrefix = text.substring(0, split)
            }
            val tail = text.substring(cachedPrefix.length)
            val result = if (tail.isEmpty()) cachedBlocks else cachedBlocks + AssistantMarkdown.parse(tail)
            lastText = text
            lastResult = result
            return result
        }

        private fun findSafeBoundary(text: String, from: Int): Int {
            var fence: String? = null
            var lastSafe = from
            var i = from
            val n = text.length
            while (i < n) {
                val lineEnd = text.indexOf('\n', i).let { if (it < 0) n else it }
                val line = text.substring(i, lineEnd)
                val trimmed = line.trimStart()
                if (FENCE.containsMatchIn(line)) {
                    fence = fenceAfter(line, fence)
                } else if (fence == null && trimmed.isEmpty() && lineEnd < n) {
                    // Blank line outside any code fence flushes every prior block cleanly.
                    lastSafe = lineEnd + 1
                }
                i = lineEnd + 1
            }
            return lastSafe
        }
    }

    private fun item(depth: Int, marker: String?, text: String): Block.Item {
        val task = TASK.find(text) ?: return Block.Item(depth, marker, tidied(text))
        return Block.Item(depth, marker, tidied(text.substring(task.range.last + 1)), done = task.groupValues[1] != " ")
    }

    /** The cells of a table's row; a bar in inline code or after a backslash is part of its cell. */
    private fun cells(line: String): List<String> {
        val row = line.trim().removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
        val cells = mutableListOf(StringBuilder())
        var code = false
        row.forEachIndexed { i, char ->
            if (char == '`') code = !code
            when {
                char == '|' && !code && row.getOrNull(i - 1) != '\\' -> cells += StringBuilder()
                char == '\\' && row.getOrNull(i + 1) == '|' -> Unit
                else -> cells.last().append(char)
            }
        }
        return cells.map { tidied(it.toString().trim()) }
    }

    /** One line of text with its inline Markdown: bold, inline code and links. */
    fun inlineText(
        text: String,
        caret: Boolean = false,
        onLinkClick: ((label: String, url: String) -> Unit)? = null,
    ): AnnotatedString = buildAnnotatedString {
        text.lines().forEachIndexed { index, line ->
            if (index > 0) append('\n')
            inline(line, onLinkClick)
        }
        if (caret) withStyle(SpanStyle(color = Ink.Faint)) { append(" ▍") }
    }

    private val KEYWORDS = setOf(
        "fun", "val", "var", "class", "object", "interface", "return", "if", "else", "when", "for", "while", "do", "in", "is", "as", "null", "true", "false",
        "def", "import", "from", "pass", "None", "True", "False", "elif", "try", "except", "finally", "with", "lambda", "yield", "async", "await", "raise",
        "function", "const", "let", "new", "this", "typeof", "export", "default", "extends", "implements", "static", "public", "private", "protected",
        "void", "int", "string", "bool", "boolean", "float", "double", "struct", "enum", "type", "switch", "case", "break", "continue", "throw", "catch",
        "package", "func", "go", "defer", "use", "pub", "fn", "impl", "mut", "match", "self", "then", "fi", "done", "echo", "select", "where",
    )
    private val TOKEN = Regex("(#.*$|//.*$|--\\s.*$)|(\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`[^`]*`)|\\b(\\d+(?:\\.\\d+)?)\\b|\\b([A-Za-z_][A-Za-z0-9_]*)\\b", RegexOption.MULTILINE)

    /** Code tinted the way an editor does it: comments, strings, numbers and common keywords. Language-blind on purpose. */
    fun highlight(code: String, comment: SpanStyle, string: SpanStyle, number: SpanStyle, keyword: SpanStyle): AnnotatedString = buildAnnotatedString {
        var cursor = 0
        TOKEN.findAll(code).forEach { match ->
            val style = when {
                match.groups[1] != null -> comment
                match.groups[2] != null -> string
                match.groups[3] != null -> number
                match.groups[4]?.value in KEYWORDS -> keyword
                else -> null
            } ?: return@forEach
            append(code.substring(cursor, match.range.first))
            withStyle(style) { append(match.value) }
            cursor = match.range.last + 1
        }
        append(code.substring(cursor))
    }

    /** A fenced block's language tag and body. */
    data class Code(val language: String, val text: String)

    /** The web addresses [line] links to; only http and https ever become links. */
    fun links(line: String): List<String> = INLINE.findAll(line).mapNotNull { match ->
        match.groups[9]?.value ?: match.groups[10]?.value?.trimEnd(*TRAILING)
    }.toList()

    private val LABEL_DOMAIN = Regex("^(?:https?://)?([A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+)(?::\\d+)?(?:/.*)?$", RegexOption.IGNORE_CASE)

    /** Lowercased host for a valid http/https URL, or null when unsupported/malformed. */
    fun linkHost(url: String): String? {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        return uri.host?.lowercase()?.takeIf { it.isNotBlank() }
    }

    fun isSafeWebUrl(url: String): Boolean = linkHost(url) != null

    /**
     * When [label] looks like a URL or domain whose host differs from [url]'s actual host, returns
     * [url]'s actual host so the UI can ask the user to confirm before opening.
     */
    fun mismatchHost(label: String, url: String): String? {
        val targetHost = linkHost(url) ?: return null
        val match = LABEL_DOMAIN.matchEntire(label.trim()) ?: return null
        val shownHost = match.groupValues[1].lowercase().removePrefix("www.")
        val normalizedTarget = targetHost.removePrefix("www.")
        return if (shownHost != normalizedTarget) targetHost else null
    }

    private fun AnnotatedString.Builder.inline(line: String, onLinkClick: ((label: String, url: String) -> Unit)? = null) {
        var cursor = 0
        INLINE.findAll(line).forEach { match ->
            append(line.substring(cursor, match.range.first))
            cursor = match.range.last + 1
            fun part(group: Int) = match.groups[group]?.value
            val marks = part(2) ?: part(4)?.let { "*" } ?: part(5)
            val formula = part(12) ?: part(13) ?: part(14)
            when {
                part(1) != null -> append(part(1)!!)
                // `__init__` is a name, not bold.
                part(5) != null && NAME.matches(part(6)!!) && marks != "_" -> append(match.value)
                // Code and links keep their look inside bold text.
                marks != null -> withStyle(when (marks.length) { 1 -> ITALIC; 2 -> BOLD; else -> BOLD.merge(ITALIC) }) { inline(part(3) ?: part(4) ?: part(6)!!, onLinkClick) }
                part(7) != null -> withAnnotation(CODE_TAG, "") { withStyle(CODE) { append(part(7)!!) } }
                part(10) != null -> {
                    val bare = part(10)!!
                    // `(see https://a.com/x)` ends before the bracket, `https://a.com/x_(y)` after it.
                    var url = bare.trimEnd(*TRAILING)
                    while (bare.length > url.length && bare[url.length] == ')' && url.count { it == '(' } > url.count { it == ')' }) url += ')'
                    link(url, url, onLinkClick)
                    if (!match.value.startsWith("<")) append(bare.substring(url.length))
                }
                part(11) != null -> withStyle(STRUCK) { inline(part(11)!!, onLinkClick) }
                formula != null -> withStyle(ITALIC) { append(formula.trim()) }
                else -> link(part(9)!!, part(8)!!, onLinkClick)
            }
        }
        append(line.substring(cursor))
    }

    private fun AnnotatedString.Builder.link(url: String, label: String, onLinkClick: ((label: String, url: String) -> Unit)?) {
        // A file of the Hermes machine opens only where something can fetch it.
        if (onLinkClick == null && !isSafeWebUrl(url)) {
            append(label)
            return
        }
        val listener = onLinkClick?.let { handler -> LinkInteractionListener { handler(label, url) } }
        withLink(LinkAnnotation.Url(url, LINK, listener)) { append(label) }
    }

    private val WEB = Regex("https?://[^\\s<>\"'`]+")

    /** What a person wrote, as it is but for its web addresses: those are links, short enough to read. */
    fun written(text: String, onLink: (String) -> Unit): AnnotatedString = buildAnnotatedString {
        var cursor = 0
        WEB.findAll(text).forEach { match ->
            val url = match.value.trimEnd(*TRAILING)
            if (!isSafeWebUrl(url)) return@forEach
            append(text.substring(cursor, match.range.first))
            withLink(LinkAnnotation.Url(url, UNDERLINED) { onLink(url) }) { append(shortUrl(url)) }
            cursor = match.range.first + url.length
        }
        append(text.substring(cursor))
    }

    /** `github.com/…/README.md` for a long address: where it leads and what is there. */
    fun shortUrl(url: String): String {
        val whole = url.substringAfter("://").removePrefix("www.").trimEnd('/')
        if (whole.length <= SHORT_URL) return whole
        val place = whole.substringBefore('?').substringBefore('#').trimEnd('/')
        val host = place.substringBefore('/')
        val last = place.substringAfterLast('/', "")
        val name = if (last.length > SHORT_NAME) last.take(SHORT_NAME) + "…" else last
        return when {
            last.isEmpty() -> "$host/…"
            place.count { it == '/' } == 1 -> "$host/$name"
            else -> "$host/…/$name"
        }
    }

    private const val SHORT_URL = 40
    private const val SHORT_NAME = 28
    private val UNDERLINED = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))

    /** Marks inline code. Its pink box is drawn behind the text, under the selection highlight, not as a span background over it. */
    const val CODE_TAG = "code"

    private val ITALIC = SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
    private val STRUCK = SpanStyle(textDecoration = TextDecoration.LineThrough)
    private val BOLD: SpanStyle get() = SpanStyle(fontWeight = FontWeight.Bold, color = Ink.Strong)
    private val QUOTED: SpanStyle get() = SpanStyle(color = Ink.Muted)
    private val CODE: SpanStyle get() = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Ink.Text)
    private val CODE_BLOCK: SpanStyle get() = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, background = Ink.Fill)
    private val LINK: TextLinkStyles get() = TextLinkStyles(SpanStyle(color = Ink.Accent, textDecoration = TextDecoration.Underline))
}
