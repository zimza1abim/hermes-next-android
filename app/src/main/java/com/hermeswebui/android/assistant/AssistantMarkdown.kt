package com.hermeswebui.android.assistant

import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withAnnotation
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * The Markdown a bot is told this app draws: text marks, headings, lists, tasks, tables, code, links, notes,
 * callouts and formulas. An answer is split into paragraph blocks so that, while it streams, only the last
 * block is laid out again.
 */
internal object AssistantMarkdown {
    private val HEADING = Regex("^#{1,6}\\s+")
    private val HEADING_END = Regex("\\s+#+$")
    private val BULLET = Regex("^(\\s*)[-*+•]\\s+")
    private val NAME = Regex("[a-z0-9_]+")
    private val TASK = Regex("^\\[([ xX])]\\s+")
    private val FENCE = Regex("^\\s*(```|~~~)")
    private val QUOTE = Regex("^\\s*>\\s?")
    private val CALLOUT = Regex("^\\s*\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]\\s*", RegexOption.IGNORE_CASE)
    private val MARKS = Regex("\\*\\*|`|~~|^#{1,6}\\s+|^\\s*>\\s?|^\\s*[-*+]\\s+(?:\\[[ xX]]\\s+)?|(?<![A-Za-z0-9*])\\*(?=\\S)|(?<=\\S)\\*(?![A-Za-z0-9*])", RegexOption.MULTILINE)
    private val WHITESPACE = Regex("\\s+")

    /** [text] on one line with its Markdown marks removed, for a list preview. */
    fun plain(text: String): String = MARKS.replace(tidied(written(prepared(text))), "").replace(WHITESPACE, " ").trim()

    /** [text] with its marks removed and its lines kept, where nothing can draw them. */
    fun unmarked(text: String): String = MARKS.replace(LINK_TEXT.replace(written(prepared(text)), "$1"), "").trim()

    private val LINK_WHOLE = Regex("!?\\[([^\\]\\n]+)]\\(([^)\\s]+)\\)")
    private val LIST_MARK = Regex("^(\\s*)[-*+]\\s+(?:\\[[ xX]]\\s+)?")
    private val LINE_MARK = Regex("^#{1,6}\\s+|^\\s*>\\s?")
    private val WORD_MARK = Regex("\\*\\*|~~|(?<![A-Za-z0-9*])\\*(?=\\S)|(?<=\\S)\\*(?![A-Za-z0-9*])")
    private val MANY_LINES = Regex("\n{3,}")

    /**
     * [text] for an app that draws no Markdown: its marks are gone, its lines, lists, code and the addresses of its
     * links stay. Pictures and files of the Hermes machine are left out, since nobody else can open them.
     */
    fun shared(text: String): String {
        val whole = prepared(AssistantMedia.extract(text).text)
        val notes = whole.lines().mapNotNull { NOTE.find(it)?.groupValues?.get(1) }.toSet()
        val out = mutableListOf<String>()
        val words = mutableListOf<String>()
        // A formula can go over several lines, so the words between two pieces of code are read together.
        fun flush() {
            if (words.isNotEmpty()) out += formulas(words.joinToString("\n")).lines().mapNotNull { said(it, notes) }
            words.clear()
        }
        var fence: String? = null
        whole.lines().forEach { line ->
            val mark = FENCE.find(line)?.groupValues?.get(1)
            when {
                // The marks around code go, what is between them is left alone.
                mark != null && (fence == null || fence == mark) -> { flush(); fence = if (fence == null) mark else null }
                fence != null -> out += line
                else -> words += line
            }
        }
        flush()
        return out.joinToString("\n").replace(MANY_LINES, "\n\n").trim()
    }

    /** A line of [shared] that is no code; null for one that only draws something. */
    private fun said(line: String, notes: Set<String>): String? {
        if (RULE.matches(line) || ('|' in line && TABLE_RULE.matches(line))) return null
        val linked = LINK_WHOLE.replace(line) { match ->
            val (label, url) = match.destructured
            if (label == url || !isSafeWebUrl(url)) label else "$label ($url)"
        }
        val noted = NOTE_LABEL.replace(linked) { if (it.groupValues[1] in notes) "[${it.groupValues[1]}]" else it.value }
        val row = if (noted.trimStart().startsWith("|")) noted.trim().trim('|').trim() else CALLOUT.replace(LINE_MARK.replace(LIST_MARK.replace(noted, "$1• "), ""), "")
        val parts = row.split('`')
        // Between two of these signs is code, where a star is a star. One alone is only a sign.
        if (parts.size % 2 == 0) return WORD_MARK.replace(tidied(row), "")
        return parts.mapIndexed { index, part -> if (index % 2 == 1) part else WORD_MARK.replace(tidied(part), "").replace("\\$", "$") }.joinToString("")
    }

    private val FORMULA_LINES = Regex("\\$\\$([\\s\\S]+?)\\$\\$|\\\\\\[([\\s\\S]+?)\\\\]|\\\\\\((.+?)\\\\\\)")
    private val FORMULA_INSIDE = Regex("(?<![\\\\$])\\$(?![\\s$])((?:[^$\\\\\\n]|\\\\.)+?)(?<!\\s)\\$(?![\\d$])")
    private val NOTE_MARK = Regex("\\[\\^[^\\]\\s]{1,24}](?!:)")

    /** [text] with its formulas as plain signs and without the marks of its notes. */
    private fun written(text: String): String {
        if ('$' !in text && '\\' !in text && "[^" !in text) return text
        return NOTE_MARK.replace(formulas(text), "").replace("\\$", "$")
    }

    private fun formulas(text: String): String {
        if ('$' !in text && '\\' !in text) return text
        val lines = FORMULA_LINES.replace(text) { match -> MathTex.linear(MathTex.parse(match.groupValues.drop(1).first(String::isNotEmpty))) }
        return FORMULA_INSIDE.replace(lines) { match -> match.groupValues[1].let { if (isFormula(it, lines.getOrNull(match.range.last + 1))) MathTex.linear(MathTex.parse(it)) else match.value } }
    }

    private val SEARCH_MARK = Regex("\uE200(?:cite)?(?:\uE202?turn\\d+[a-z]+\\d+)+\uE201?|citeturn\\d+search\\d+(?:turn\\d+search\\d+)*")
    private const val THOUGHT_TAGS = "think|thinking|reasoning|thought|reasoning_scratchpad|scratchpad|analysis"
    /** A thought the model wrote into its answer: from a tag that begins a line to where it closes, or to the end. */
    private val THOUGHT = Regex("(^|\\n)[ \\t]*<($THOUGHT_TAGS)>[\\s\\S]*?(?:</\\2>\\s*|$)", RegexOption.IGNORE_CASE)
    private val THOUGHT_END = Regex("(^|\\n)[ \\t]*</(?:$THOUGHT_TAGS)>[ \\t]*", RegexOption.IGNORE_CASE)
    private val DEFINITION = Regex("^ {0,3}\\[([^\\]^][^\\]]*)]:\\s+<?((?:https?://|~?/)\\S*?)>?(?:\\s+(?:\"[^\"]*\"|'[^']*'|\\([^)]*\\)))?\\s*$")
    private val REFERENCE = Regex("(?<![!\\\\\\]\\[])\\[([^\\]\\[^][^\\]\\[]*)](?:\\[([^\\]\\[]*)])?(?![\\[(:])")
    private val NOTE = Regex("^ {0,3}\\[\\^([^\\]\\s]+)]:\\s*(.*)$")
    private val NOTE_LABEL = Regex("\\[\\^([^\\]\\s]{1,24})]")

    /**
     * [text] as it is meant to be read: without a thought or a search tool's marks that slipped into it, with links
     * that are named at its end in their places, and with its notes numbered.
     */
    fun prepared(text: String): String {
        var out = DiscoverTalk.shown(text)
        if ('\uE200' in out || "citeturn" in out) out = SEARCH_MARK.replace(out, "")
        if ('<' in out) {
            val whole = out
            fun inCode(at: Int) = whole.substring(0, at).lineSequence().count(FENCE::containsMatchIn) % 2 == 1
            out = THOUGHT.replace(whole) { if (inCode(it.range.first)) it.value else it.groupValues[1] }
            if ("</" in out) out = THOUGHT_END.replace(out) { if (out == whole && inCode(it.range.first)) it.value else it.groupValues[1] }
        }
        return if ("]:" in out) placed(out) else out
    }

    private fun placed(text: String): String {
        val lines = text.lines()
        // Most text with these signs in it defines nothing; it is read with every word that arrives.
        if (lines.none { "]:" in it && (DEFINITION.containsMatchIn(it) || NOTE.containsMatchIn(it)) }) return text
        var open: String? = null
        // Whether each line is code: nothing in there is a link or a note.
        val code = lines.map { line -> val before = open; open = openAfter(line, open); before != null || open != null }
        val links = mutableMapOf<String, String>()
        val labels = mutableSetOf<String>()
        lines.forEachIndexed { index, line ->
            if (code[index]) return@forEachIndexed
            if ("]:" !in line) return@forEachIndexed
            DEFINITION.find(line)?.let { links.putIfAbsent(it.groupValues[1].lowercase(), it.groupValues[2]) }
            NOTE.find(line)?.let { labels += it.groupValues[1] }
        }
        val numbers = mutableMapOf<String, Int>()
        val renumber = labels.any { label -> label.any { !it.isDigit() } }
        val used = mutableSetOf<String>()
        fun words(line: String): String {
            var quoted = false
            return line.split('`').joinToString("`") { part ->
                val read = if (quoted) part else REFERENCE.replace(part) { match ->
                    val id = match.groupValues[2].ifEmpty { match.groupValues[1] }.lowercase()
                    links[id]?.let { url -> used += id; "[${match.groupValues[1]}]($url)" } ?: match.value
                }.let { linked -> if (!renumber) linked else NOTE_LABEL.replace(linked) { match -> match.groupValues[1].let { if (it in labels) "[^${numbers.getOrPut(it) { numbers.size + 1 }}]" else match.value } } }
                read.also { quoted = !quoted }
            }
        }
        val read = lines.mapIndexed { index, line -> if (code[index] || ("]:" in line && DEFINITION.containsMatchIn(line))) line else words(line) }
        // An address nothing leads to stays to be seen.
        return read.filterIndexed { index, line -> code[index] || "]:" !in line || DEFINITION.find(line)?.groupValues?.get(1)?.lowercase() !in used }.joinToString("\n")
    }

    /** Whether what stands between two `$` is a formula and not two prices or two names of a shell. */
    private fun isFormula(body: String, next: Char?): Boolean {
        val bare = WORDS_INSIDE.replace(body, "")
        // Words of ours between two `$` are a sentence, unless a command says otherwise.
        if (!COMMAND.containsMatchIn(bare) && bare.any { it.code >= 0x1100 && it.code !in 0x2000..0x2BFF && !it.isSurrogate() }) return false
        if (body[0].isDigit() && (body.last() in "+-*/=<>^_,;:(~–" || "http" in body)) return false
        if (next == null || (next !in 'a'..'z' && next !in 'A'..'Z' && next != '_')) return true
        return FORMULA_SIGN.containsMatchIn(body) && !SHELL_NAME.containsMatchIn(body)
    }

    private val WORDS_INSIDE = Regex("\\\\(?:text|textbf|textit|textrm|mathrm|mbox|operatorname|tag)\\{[^{}]*\\}")
    private val COMMAND = Regex("\\\\[A-Za-z]")
    private val FORMULA_SIGN = Regex("\\\\[A-Za-z]|[+*/=<>^_{}]")
    private val SHELL_NAME = Regex("^\\{?[A-Z][A-Z0-9_]{2,}")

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
     * A formula, an escaped mark, bold (also in italics), inline code, a Markdown link to the web or to a file of the
     * Hermes machine, a bare web address, italics, struck-out words, or the mark of a note.
     */
    private val INLINE = Regex(
        // 1. A single `$` opens right before a sign and closes right after one, as Pandoc has it.
        "(\\$\\$.+?\\$\\$|\\\\\\(.+?\\\\\\)|\\\\\\[.+?\\\\]|(?<![\\\\$])\\$(?![\\s$])(?:[^$\\\\]|\\\\.)+?(?<!\\s)\\$(?![\\d$]))" +
            "|\\\\([\\\\`*_{}\\[\\]()#+.!|~>$-])" + // 2
            // 3, 4; then 5: `5*3*2` is a sum. Latin letters are named: what `\\w` is differs between Android and the JVM.
            "|(\\*{2,3})(?=\\S)(.+?)(?<=\\S)\\3|(?<![A-Za-z0-9*])\\*(?=[^\\s*])([^*]+?)(?<=[^\\s*])\\*(?![A-Za-z0-9*])" +
            "|(?<![\\p{L}\\p{N}_])(_{1,3})(?=\\S)(.+?)(?<=\\S)\\6(?![A-Za-z0-9_])" + // 6, 7
            "|`([^`]+)`" + // 8
            "|\\[([^\\]]+)]\\(<?((?:https?://|#media:|file://|~?/)(?:[^()\\s<>]|\\([^()\\s]*\\))+)>?(?:\\s+(?:\"[^\"]*\"|'[^']*'))?\\)" + // 9 label, 10 address
            "|<?(https?://[^\\s<>\"']+|(?<![A-Za-z0-9/@.])www\\.[A-Za-z0-9-]+\\.[^\\s<>\"']+)>?" + // 11
            "|~~(?=\\S)(.+?)(?<=\\S)~~" + // 12
            "|\\[\\^([^\\]\\s]{1,24})]", // 13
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
            fence = openAfter(line, fence)
            if (line.isBlank() && fence == null) flush() else current.append(line).append('\n')
        }
        flush()
        return blocks
    }

    /** What closes the code block or the formula that is open after [line], given the one [open] before it. */
    private fun openAfter(line: String, open: String?): String? {
        val mark = FENCE.find(line)?.groupValues?.get(1)
        // A code block inside what looked like a formula: it was none.
        if (open in FORMULA_ENDS) return mark ?: open.takeIf { it!! !in line }
        if (mark != null) return if (open == null) mark else open.takeIf { it != mark }
        return open ?: formulaEnd(line)
    }

    private val FORMULA_ENDS = setOf("$$", "\\]")

    /** What closes the formula [line] opens without closing it; null when it opens none. */
    private fun formulaEnd(line: String): String? {
        val start = line.trimStart()
        val end = when { start.startsWith("$$") -> "$$"; start.startsWith("\\[") -> "\\]"; else -> return null }
        val rest = start.drop(2)
        return end.takeIf { it !in rest && (rest.isBlank() || isTex(rest)) }
    }

    private fun isTex(text: String) = '\\' in text || text.none { it.code >= 0x1100 && it.code !in 0x2000..0x2BFF }

    /** The formula on lines of its own that begins at line [from], and the line after it; null when none does. */
    private fun formulaAt(lines: List<String>, from: Int): Pair<Block.Formula, Int>? {
        val start = lines[from].trimStart()
        if (!start.startsWith("$$") && !start.startsWith("\\[")) return null
        val end = if (start[0] == '$') "$$" else "\\]"
        val rest = start.drop(2)
        if (end in rest) {
            val after = rest.substringAfter(end).trim()
            // With words behind it, it stands in a sentence.
            return if (rest.substringBefore(end).isBlank() || (after.isNotEmpty() && after !in PUNCTUATION)) null else Block.Formula(rest.substringBefore(end).trim() + after) to from + 1
        }
        if (formulaEnd(lines[from]) == null) return null
        val body = mutableListOf(rest)
        for (index in from + 1 until lines.size) {
            val line = lines[index]
            if (FENCE.containsMatchIn(line)) return null
            if (end in line) {
                val after = line.substringAfter(end).trim()
                body += line.substringBefore(end)
                val tex = body.joinToString("\n").trim()
                return if (tex.isEmpty() || (after.isNotEmpty() && after !in PUNCTUATION)) null else Block.Formula(tex + after) to index + 1
            }
            body += line
        }
        // Still being written: it goes as far as its lines do.
        val written = body.takeWhile { it.isNotBlank() || it === rest }
        val tex = written.joinToString("\n").trim()
        return if (tex.isEmpty() || !isTex(tex)) null else Block.Formula(tex) to from + written.size
    }

    private val PUNCTUATION = setOf(".", ",", ";", "。")

    /** One piece of an answer, each drawn in its own way. */
    sealed interface Block {
        data class Heading(val level: Int, val text: String) : Block
        data class Paragraph(val text: String) : Block
        /** [marker] is the number of an ordered item ("3."), or null for a bullet. */
        data class Item(val depth: Int, val marker: String?, val text: String, /** Of a task: whether it is done. */ val done: Boolean? = null)
        data class Items(val items: List<Item>) : Block
        /** [text] is Markdown of its own; [kind] is the callout it opens with (`[!NOTE]`), in lower case. */
        data class Quote(val text: String, val kind: String? = null) : Block
        data class Formula(val tex: String) : Block
        /** What a mark in the text (`[^1]`) refers to. */
        data class Note(val label: String, val text: String) : Block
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
        var ahead: Pair<Block.Formula, Int>? = null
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
                    val language = trimmed.drop(3).trim().take(24)
                    out += if (language.equals("math", ignoreCase = true)) Block.Formula(body.joinToString("\n")) else Block.Fence(Code(language, body.joinToString("\n")))
                }
                line.isBlank() -> flush()
                (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) && formulaAt(lines, i).also { ahead = it } != null -> {
                    flush()
                    val (formula, next) = ahead!!
                    out += formula
                    i = next - 1
                }
                NOTE.containsMatchIn(line) -> {
                    flush()
                    val (label, first) = NOTE.find(line)!!.destructured
                    val words = mutableListOf(first)
                    while (i + 1 < lines.size && lines[i + 1].startsWith("  ") && lines[i + 1].isNotBlank()) words += lines[++i].trim()
                    out += Block.Note(label, words.joinToString("\n", transform = ::tidied).trim())
                }
                // A double line under words makes them a heading; a single one there is mostly meant as a rule.
                paragraph.isNotBlank() && !paragraph.trimEnd().contains('\n') && UNDERLINE.matches(line) -> {
                    val title = paragraph.toString().trim()
                    paragraph.setLength(0)
                    out += Block.Heading(1, tidied(title))
                }
                HEADING.containsMatchIn(line) -> {
                    flush()
                    out += Block.Heading(trimmed.takeWhile { it == '#' }.length, tidied(trimmed.trimStart('#').trim().replace(HEADING_END, "")))
                }
                RULE.matches(line) -> {
                    flush()
                    out += Block.Rule
                }
                QUOTE.containsMatchIn(line) -> {
                    flush()
                    val quoted = mutableListOf<String>()
                    while (i < lines.size && QUOTE.containsMatchIn(lines[i])) quoted += QUOTE.replaceFirst(lines[i++], "")
                    i--
                    val kind = CALLOUT.find(quoted.first())?.also { quoted[0] = quoted[0].substring(it.range.last + 1) }?.groupValues?.get(1)?.lowercase()
                    out += Block.Quote(quoted.joinToString("\n").trim('\n'), kind)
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
                            // Code or a formula in an item is a block of its own; the list goes on after it.
                            FENCE.containsMatchIn(current) || formulaAt(lines, i) != null -> break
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
     * after the last safe blank-line boundary (outside any open code fence or formula) is reparsed.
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
                fence = openAfter(line, fence)
                if (fence == null && trimmed.isEmpty() && lineEnd < n) {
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
        match.groups[10]?.value ?: match.groups[11]?.value?.trimEnd(*TRAILING)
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
        var match = INLINE.find(line)
        while (match != null) {
            append(line.substring(cursor, match.range.first))
            cursor = match.range.last + 1
            fun part(group: Int) = match!!.groups[group]?.value
            val marks = part(3) ?: part(5)?.let { "*" } ?: part(6)
            val formula = part(1)?.let { if (it.startsWith("$") && !it.startsWith("$$")) it.drop(1).dropLast(1) else it.drop(2).dropLast(2) }
            when {
                formula != null && line[match.range.first] == '$' && line[match.range.first + 1] != '$' && !isFormula(formula, line.getOrNull(cursor)) -> {
                    // A price: only its sign is taken, and what follows is read anew.
                    append('$')
                    cursor = match.range.first + 1
                }
                formula != null -> formula(formula)
                part(2) != null -> append(part(2)!!)
                // `__init__` is a name, not bold.
                part(6) != null && NAME.matches(part(7)!!) && marks != "_" -> append(match.value)
                // Code and links keep their look inside bold text.
                marks != null -> withStyle(when (marks.length) { 1 -> ITALIC; 2 -> BOLD; else -> BOLD.merge(ITALIC) }) { inline(part(4) ?: part(5) ?: part(7)!!, onLinkClick) }
                part(8) != null -> withAnnotation(CODE_TAG, "") { withStyle(CODE) { append(part(8)!!) } }
                part(11) != null -> {
                    val bare = part(11)!!
                    // `(see https://a.com/x)` ends before the bracket, `https://a.com/x_(y)` after it.
                    var url = bare.trimEnd(*TRAILING)
                    while (bare.length > url.length && bare[url.length] == ')' && url.count { it == '(' } > url.count { it == ')' }) url += ')'
                    link(if (url.startsWith("www.")) "https://$url" else url, url, onLinkClick)
                    if (!match.value.startsWith("<")) append(bare.substring(url.length))
                }
                part(12) != null -> withStyle(STRUCK) { inline(part(12)!!, onLinkClick) }
                part(13) != null -> withStyle(RAISED) { link(NOTE_LINK + part(13)!!, part(13)!!, onLinkClick) }
                else -> link(part(10)!!, part(9)!!, onLinkClick)
            }
            match = INLINE.find(line, cursor)
        }
        append(line.substring(cursor))
    }

    /** A formula inside a sentence: what runs on is text and can wrap, what stands over something else has a place left for its drawing. */
    private fun AnnotatedString.Builder.formula(tex: String) {
        val parts = MathTex.parts(MathTex.parse(tex))
        val gaps = MathLayout.gaps(parts)
        parts.forEachIndexed { index, part ->
            if (gaps[index] > 0f) append(if (gaps[index] > 0.2f) ' ' else '\u2009')
            if (MathTex.isFlat(part)) signs(part, small = false)
            else "$index:$tex".let { place -> withAnnotation(FORMULA_TAG, place) { appendInlineContent(place, MathTex.linear(part).ifEmpty { " " }) } }
        }
    }

    private fun AnnotatedString.Builder.signs(node: MathTex.Node, small: Boolean) {
        when (node) {
            is MathTex.Sym -> if (node.face == MathTex.Face.TEXT) append(node.text) else withStyle(when (node.face) { MathTex.Face.ITALIC -> SIGN.merge(ITALIC); MathTex.Face.BOLD -> SIGN.merge(BOLD); MathTex.Face.MONO -> CODE; else -> SIGN }) { append(node.text) }
            is MathTex.Big -> withStyle(SIGN) { append(node.text) }
            is MathTex.Space -> if (node.em > 0f) append(if (node.em >= 0.25f) " ".repeat(maxOf(1, (node.em * 2).toInt())) else "\u2009")
            is MathTex.Row -> {
                val gaps = MathLayout.gaps(node.nodes, small)
                node.nodes.forEachIndexed { index, part ->
                    if (gaps[index] > 0f) append(if (gaps[index] > 0.2f) ' ' else '\u2009')
                    signs(part, small)
                }
            }
            is MathTex.Scripts -> {
                signs(node.base, small)
                withStyle(SpanStyle(fontSize = 0.72.em, baselineShift = BaselineShift(if (node.sup != null) 0.42f else -0.2f))) { signs(node.sup ?: node.sub!!, small = true) }
            }
            else -> append(MathTex.linear(node))
        }
    }

    private fun AnnotatedString.Builder.link(url: String, label: String, onLinkClick: ((label: String, url: String) -> Unit)?) {
        // A file of the Hermes machine opens only where something can fetch it.
        if (onLinkClick == null && !isSafeWebUrl(url)) {
            append(label)
            return
        }
        val listener = onLinkClick?.let { handler -> LinkInteractionListener { handler(label, url) } }
        withLink(LinkAnnotation.Url(url, if (url.startsWith(NOTE_LINK)) NOTE_STYLE else LINK, listener)) { append(label) }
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

    /** Marks the place of a formula's drawing: the part of the formula it is, and the formula. */
    const val FORMULA_TAG = "formula"
    /** A link to a note of the same answer, with the note's label behind it. */
    const val NOTE_LINK = "#note:"

    private val SIGN = SpanStyle(fontFamily = FontFamily.Serif)
    private val RAISED = SpanStyle(fontSize = 0.72.em, baselineShift = BaselineShift(0.42f))
    private val NOTE_STYLE: TextLinkStyles get() = TextLinkStyles(SpanStyle(color = Ink.Accent, fontWeight = FontWeight.SemiBold))
    private val ITALIC = SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
    private val STRUCK = SpanStyle(textDecoration = TextDecoration.LineThrough)
    private val BOLD: SpanStyle get() = SpanStyle(fontWeight = FontWeight.Bold, color = Ink.Strong)
    private val CODE: SpanStyle get() = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Ink.Text)
    private val LINK: TextLinkStyles get() = TextLinkStyles(SpanStyle(color = Ink.Accent, textDecoration = TextDecoration.Underline))
}
