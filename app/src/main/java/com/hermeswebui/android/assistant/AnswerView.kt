package com.hermeswebui.android.assistant

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.ReportGmailerrorred
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R
import kotlinx.coroutines.delay

/*
 * An answer as it is drawn: its text, lists, quotes, notes, tables and code.
 */

/**
 * How an answer's blocks are laid out: text that runs on shares one bubble; code and tables, which need
 * the width, stand on their own between bubbles. Ranges of indices into [blocks], in order.
 */
internal fun answerParts(blocks: List<AssistantMarkdown.Block>): List<IntRange> {
    fun alone(block: AssistantMarkdown.Block) = block is AssistantMarkdown.Block.Fence || block is AssistantMarkdown.Block.Table
    val parts = mutableListOf<IntRange>()
    blocks.forEachIndexed { index, block ->
        val last = parts.lastOrNull()
        if (last != null && !alone(block) && !alone(blocks[last.last])) parts[parts.lastIndex] = last.first..index
        else parts += index..index
    }
    return parts
}

/** The answer block by block: settled prefix chunks are cached for both media extraction and Markdown parsing. */
@Composable
internal fun Answer(shown: String, writing: Boolean, away: Boolean = false) {
    // Images the answer names are drawn as pictures under its text, not as their Markdown or file path.
    // Of a bot that is [away], on another machine, nothing is fetched: what it names is only named.
    val mediaExtractor = remember { AssistantMedia.IncrementalExtractor() }
    val media = remember(shown, away, writing) {
        mediaExtractor.extract(if (writing) AssistantMedia.withoutOpenTag(shown) else shown).let { found ->
            if (!away) return@let found
            val (written, named) = found.sources.partition { it.startsWith("data:") }
            found.copy(sources = written, files = named + found.files)
        }
    }
    val parser = remember { AssistantMarkdown.IncrementalParser() }
    val blocks = remember(media.text) { parser.parse(AssistantMarkdown.prepared(media.text)) }
    var note by remember { mutableStateOf<AssistantMarkdown.Block.Note?>(null) }
    val uriHandler = LocalUriHandler.current
    var pendingLink by remember { mutableStateOf<Pair<String, String>?>(null) }
    var linkError by remember { mutableStateOf<String?>(null) }
    val resources = LocalResources.current
    val saver = LocalFileSaver.current
    val context = LocalContext.current
    // Looked at when a link is tapped. As a key it would make every word that arrives draw the whole answer again.
    val latestBlocks by rememberUpdatedState(blocks)
    val openUrl: (String) -> Unit = remember(uriHandler, resources, saver) {
        click@{ url ->
            if (url.startsWith(AssistantMarkdown.NOTE_LINK)) {
                note = latestBlocks.firstNotNullOfOrNull { block -> (block as? AssistantMarkdown.Block.Note)?.takeIf { it.label == url.removePrefix(AssistantMarkdown.NOTE_LINK) } }
                return@click
            }
            val file = if (AssistantMarkdown.isSafeWebUrl(url)) null else AssistantMedia.linkedFile(url)
            if (file != null && saver != null) {
                saver(file) { said -> android.widget.Toast.makeText(context.applicationContext, said, android.widget.Toast.LENGTH_SHORT).show() }
            } else if (!AssistantMarkdown.isSafeWebUrl(url)) {
                linkError = resources.getString(R.string.assistant_link_unopenable)
            } else {
                runCatching { uriHandler.openUri(url) }.onFailure {
                    linkError = resources.getString(R.string.assistant_link_no_app)
                }
            }
        }
    }
    val onLinkClick: (String, String) -> Unit = remember(openUrl) {
        { label, url ->
            if (AssistantMarkdown.mismatchHost(label, url) != null) {
                pendingLink = label to url
            } else {
                openUrl(url)
            }
        }
    }
    val parts = remember(blocks) { answerParts(blocks) }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            parts.forEachIndexed { position, part ->
                val shape = bubbleShape(joinsAbove = position > 0, joinsBelow = position < parts.lastIndex)
                when (val only = blocks[part.first]) {
                    is AssistantMarkdown.Block.Fence -> FenceBlock(only.code, shape, writing = writing && part.last == blocks.lastIndex)
                    is AssistantMarkdown.Block.Table -> TableBlock(only, shape, onLinkClick)
                    else -> Column(
                        Modifier.padding(end = 28.dp).clip(shape).background(Ink.Fill).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp),
                    ) {
                        part.forEach { index ->
                            // The notes stand under the answer, apart from it.
                            if (blocks[index] is AssistantMarkdown.Block.Note && index > part.first && blocks[index - 1] !is AssistantMarkdown.Block.Note) Box(Modifier.padding(top = 2.dp).width(44.dp).height(1.dp).background(Ink.FillStrong))
                            ProseBlock(blocks[index], tail = writing && index == blocks.lastIndex, onLinkClick)
                        }
                    }
                }
            }
        }
    }
    if (media.sources.isNotEmpty()) MediaStrip(media.sources, modifier = Modifier.padding(top = if (blocks.isEmpty()) 0.dp else 10.dp))
    if (media.files.isNotEmpty()) FileCards(media.files, Modifier.padding(top = if (blocks.isEmpty() && media.sources.isEmpty()) 0.dp else 8.dp, end = 28.dp))
    note?.let { shownNote ->
        InkSheet(onDismiss = { note = null }) {
            Text(stringResource(R.string.answer_note, shownNote.label), style = InkType.Title, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
            val words = remember(shownNote, onLinkClick) { AssistantMarkdown.inlineText(shownNote.text, onLinkClick = onLinkClick) }
            MarkdownText(words, base = InkType.Body, modifier = Modifier.padding(horizontal = 6.dp))
        }
    }
    pendingLink?.let { (label, url) ->
        val actualHost = AssistantMarkdown.linkHost(url) ?: url
        ConfirmDialog(
            stringResource(R.string.assistant_link_mismatch_title), stringResource(R.string.assistant_link_mismatch_body, label, actualHost),
            stringResource(R.string.assistant_action_open), onDismiss = { pendingLink = null },
        ) { pendingLink = null; openUrl(url) }
    }
    linkError?.let { message ->
        InkDialog({ linkError = null }) {
            Text(stringResource(R.string.assistant_link_error_title), style = InkType.Title)
            Text(message, style = InkType.Body.copy(fontSize = 15.sp, lineHeight = 22.sp, color = Ink.Muted))
            PillButton(stringResource(R.string.assistant_action_confirm), filled = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { linkError = null }
        }
    }
}

@Composable
private fun ProseBlock(block: AssistantMarkdown.Block, tail: Boolean, onLinkClick: (String, String) -> Unit, color: Color = Ink.Text) {
    when (block) {
        is AssistantMarkdown.Block.Paragraph -> {
            val styled = remember(block, tail, onLinkClick) { AssistantMarkdown.inlineText(block.text, caret = tail, onLinkClick = onLinkClick).let { if (tail) fadingTail(it) else it } }
            MarkdownText(styled, base = InkType.Body.copy(color = color))
        }
        is AssistantMarkdown.Block.Heading -> HeadingBlock(block, onLinkClick)
        is AssistantMarkdown.Block.Items -> ItemsBlock(block, tail, onLinkClick, color)
        is AssistantMarkdown.Block.Formula -> FormulaBlock(block.tex, color)
        is AssistantMarkdown.Block.Note -> NoteBlock(block, onLinkClick)
        is AssistantMarkdown.Block.Quote -> QuoteBlock(block, onLinkClick)
        AssistantMarkdown.Block.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(1.dp).background(Ink.FillStrong))
        is AssistantMarkdown.Block.Fence, is AssistantMarkdown.Block.Table -> Unit
    }
}

@Composable
private fun HeadingBlock(block: AssistantMarkdown.Block.Heading, onLinkClick: (String, String) -> Unit) {
    val size = when (block.level) { 1 -> 20.sp; 2 -> 18.sp; else -> 16.5.sp }
    val styled = remember(block, onLinkClick) { AssistantMarkdown.inlineText(block.text, onLinkClick = onLinkClick) }
    MarkdownText(
        styled,
        base = InkType.Body.copy(fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight.Bold, color = Ink.Strong),
        modifier = Modifier.padding(top = if (block.level <= 2) 4.dp else 2.dp),
    )
}

@Composable
private fun ItemsBlock(block: AssistantMarkdown.Block.Items, tail: Boolean, onLinkClick: (String, String) -> Unit, color: Color = Ink.Text) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        block.items.forEachIndexed { index, item ->
            val last = tail && index == block.items.lastIndex
            val styled = remember(item, last, onLinkClick) { AssistantMarkdown.inlineText(item.text, caret = last, onLinkClick = onLinkClick).let { if (last) fadingTail(it) else it } }
            // The marker sits in its own column, so a wrapped line lines up with the text above it.
            Row(Modifier.padding(start = (item.depth.coerceAtMost(4) * 16).dp)) {
                if (item.marker != null) Text(item.marker, style = InkType.Body.copy(color = Ink.Muted, fontWeight = FontWeight.Medium), modifier = Modifier.widthIn(min = 24.dp).alignByBaseline())
                // A task's box, and the dot, sit at half a line, whatever size the phone draws text at.
                else if (item.done != null) Box(Modifier.width(28.dp).height(with(LocalDensity.current) { InkType.Body.lineHeight.toDp() }), contentAlignment = Alignment.CenterStart) {
                    Icon(if (item.done) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, stringResource(if (item.done) R.string.assistant_task_done else R.string.assistant_task_open),
                        tint = if (item.done) Ink.Accent else Ink.Muted, modifier = Modifier.size(19.dp))
                } else Box(Modifier.width(17.dp).height(with(LocalDensity.current) { InkType.Body.lineHeight.toDp() }), contentAlignment = Alignment.CenterStart) { Box(Modifier.size(5.dp).clip(CircleShape).background(if (item.depth == 0) Ink.Text else Ink.Faint)) }
                MarkdownText(styled, base = InkType.Body.copy(color = color), modifier = Modifier.weight(1f).then(if (item.marker != null) Modifier.alignByBaseline() else Modifier))
            }
        }
    }
}

@Composable
private fun QuoteBlock(block: AssistantMarkdown.Block.Quote, onLinkClick: (String, String) -> Unit) {
    val inside = remember(block) { AssistantMarkdown.parse(block.text) }
    val callout = when (block.kind) {
        "note" -> Triple(R.string.callout_note, Icons.Rounded.Info, Ink.Accent)
        "tip" -> Triple(R.string.callout_tip, Icons.Rounded.Lightbulb, Ink.Green)
        "important" -> Triple(R.string.callout_important, Icons.Rounded.PriorityHigh, Ink.Accent)
        "warning" -> Triple(R.string.callout_warning, Icons.Rounded.WarningAmber, Ink.Amber)
        "caution" -> Triple(R.string.callout_caution, Icons.Rounded.ReportGmailerrorred, Ink.Red)
        else -> null
    }
    val bar = callout?.third ?: Ink.Faint
    // The bar is as high as what is quoted; code and wide tables in there cannot be asked for their height first.
    Column(Modifier.fillMaxWidth().drawBehind { drawRoundRect(bar, size = Size(3.dp.toPx(), size.height), cornerRadius = CornerRadius(1.5.dp.toPx())) }.padding(start = 15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (callout != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(callout.second, null, tint = bar, modifier = Modifier.size(18.dp))
            Text(stringResource(callout.first), style = InkType.Label.copy(color = Ink.Strong, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 6.dp))
        }
        inside.forEach { part ->
            when (part) {
                is AssistantMarkdown.Block.Fence -> FenceBlock(part.code, BlockShape, writing = false)
                is AssistantMarkdown.Block.Table -> TableBlock(part, BlockShape, onLinkClick)
                else -> ProseBlock(part, tail = false, onLinkClick, color = if (callout == null) Ink.Muted else Ink.Text)
            }
        }
    }
}

/** What a mark in the answer refers to, small and under it. */
@Composable
private fun NoteBlock(block: AssistantMarkdown.Block.Note, onLinkClick: (String, String) -> Unit) {
    val styled = remember(block, onLinkClick) { AssistantMarkdown.inlineText(block.text, onLinkClick = onLinkClick) }
    Row {
        Text(block.label, style = InkType.Meta.copy(color = Ink.Accent, fontWeight = FontWeight.SemiBold), modifier = Modifier.widthIn(min = 18.dp).padding(end = 6.dp).alignByBaseline())
        MarkdownText(styled, base = InkType.Label, modifier = Modifier.weight(1f, fill = false).alignByBaseline())
    }
}

/**
 * Answer text whose inline code sits in grey boxes. The boxes are drawn behind the text, so a selection's
 * highlight shows over them; a span background would be painted over the highlight and hide it.
 */
@Composable
private fun MarkdownText(plain: AnnotatedString, base: TextStyle, modifier: Modifier = Modifier) {
    val named = pilled(plain, base)
    val text = named.text
    val (formulas, high) = formulasIn(text, base)
    // A line with a fraction in it grows; every other keeps its height.
    val style = if (high) base.copy(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None, LineHeightStyle.Mode.Minimum)) else base
    val places = if (formulas.isEmpty()) named.pills else named.pills + formulas
    val codes = remember(text) { text.getStringAnnotations(AssistantMarkdown.CODE_TAG, 0, text.length) }
    if (codes.isEmpty()) {
        Text(text, style = style, inlineContent = places, modifier = modifier)
        return
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text,
        style = style,
        inlineContent = places,
        onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
            val result = layout?.takeIf { it.layoutInput.text == text } ?: return@drawBehind
            val corner = CornerRadius(5.dp.toPx())
            val pad = 1.5.dp.toPx()
            val em = result.layoutInput.style.fontSize.toPx()
            codes.forEach { code ->
                val last = (code.end - 1).coerceAtMost(text.length - 1)
                if (last < code.start) return@forEach
                // One box per line the code runs across.
                for (line in result.getLineForOffset(code.start)..result.getLineForOffset(last)) {
                    val from = maxOf(code.start, result.getLineStart(line))
                    val to = minOf(last, result.getLineEnd(line, visibleEnd = true) - 1)
                    if (to < from) continue
                    val head = result.getBoundingBox(from)
                    val tail = result.getBoundingBox(to)
                    val (top, bottom) = codeBox(result.getLineBaseline(line), em, result.getLineTop(line), result.getLineBottom(line), gap = 2.dp.toPx())
                    drawRoundRect(
                        Ink.FillStrong,
                        topLeft = Offset(minOf(head.left, tail.left) - pad, top),
                        size = Size(maxOf(head.right, tail.right) - minOf(head.left, tail.left) + pad * 2, bottom - top),
                        cornerRadius = corner,
                    )
                }
            }
        },
    )
}

/**
 * Where the box behind inline code begins and ends in a line: around the letters, [em] high, not around the
 * whole line, and never nearer than [gap] to the line's edges, so boxes on two lines stay apart in any font.
 */
internal fun codeBox(baseline: Float, em: Float, lineTop: Float, lineBottom: Float, gap: Float): Pair<Float, Float> =
    maxOf(baseline - 0.94f * em, lineTop + gap) to minOf(baseline + 0.28f * em, lineBottom - gap)

internal data class TableGridMetrics(
    val colWidths: IntArray,
    val rowHeights: IntArray,
    val colOffsets: IntArray,
    val rowOffsets: IntArray,
    val totalWidth: Int,
    val totalHeight: Int,
)

internal fun computeTableGrid(colWidths: IntArray, rowHeights: IntArray): TableGridMetrics {
    val colOffsets = IntArray(colWidths.size)
    var x = 0
    for (c in colWidths.indices) {
        colOffsets[c] = x
        x += colWidths[c]
    }
    val rowOffsets = IntArray(rowHeights.size)
    var y = 0
    for (r in rowHeights.indices) {
        rowOffsets[r] = y
        y += rowHeights[r]
    }
    return TableGridMetrics(colWidths, rowHeights, colOffsets, rowOffsets, x, y)
}

/** A table that scrolls sideways when it is wider than the screen; every column is as wide as its widest cell and every row aligns across columns. */
@Composable
private fun TableBlock(block: AssistantMarkdown.Block.Table, shape: Shape, onLinkClick: (String, String) -> Unit) {
    val rowCount = block.rows.size
    val columns = block.rows.maxOfOrNull { it.size } ?: 0
    if (rowCount == 0 || columns == 0) return
    Box(Modifier.clip(shape).border(1.dp, Ink.Hairline, shape).horizontalScroll(rememberScrollState())) {
        androidx.compose.ui.layout.Layout(
            content = {
                for (row in 0 until rowCount) {
                    val cells = block.rows[row]
                    for (column in 0 until columns) {
                        val styled = remember(cells, column, onLinkClick) { AssistantMarkdown.inlineText(cells.getOrElse(column) { "" }, onLinkClick = onLinkClick) }
                        MarkdownText(
                            styled,
                            base = InkType.Body.copy(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = if (row == 0) FontWeight.Bold else FontWeight.Normal, color = if (row == 0) Ink.Strong else Ink.Text),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                for (row in 0 until rowCount) {
                    Box(Modifier.background(if (row == 0) Ink.Fill else Color.Transparent))
                }
            },
        ) { measurables, _ ->
            val cellCount = rowCount * columns
            val maxCellPx = 240.dp.roundToPx()
            val colWidths = IntArray(columns)
            for (c in 0 until columns) {
                var w = 0
                for (r in 0 until rowCount) {
                    val intrinsic = measurables[r * columns + c].maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity)
                    if (intrinsic > w) w = intrinsic
                }
                colWidths[c] = w.coerceAtMost(maxCellPx)
            }
            val cellPlaceables = Array(cellCount) { index ->
                val c = index % columns
                measurables[index].measure(androidx.compose.ui.unit.Constraints(minWidth = colWidths[c], maxWidth = colWidths[c]))
            }
            val rowHeights = IntArray(rowCount)
            for (r in 0 until rowCount) {
                var h = 0
                for (c in 0 until columns) {
                    val ch = cellPlaceables[r * columns + c].height
                    if (ch > h) h = ch
                }
                rowHeights[r] = h
            }
            val metrics = computeTableGrid(colWidths, rowHeights)
            val bgPlaceables = Array(rowCount) { r ->
                measurables[cellCount + r].measure(androidx.compose.ui.unit.Constraints.fixed(metrics.totalWidth, metrics.rowHeights[r]))
            }
            layout(metrics.totalWidth, metrics.totalHeight) {
                for (r in 0 until rowCount) {
                    bgPlaceables[r].placeRelative(0, metrics.rowOffsets[r])
                }
                for (r in 0 until rowCount) {
                    for (c in 0 until columns) {
                        cellPlaceables[r * columns + c].placeRelative(metrics.colOffsets[c], metrics.rowOffsets[r])
                    }
                }
            }
        }
    }
}

/** A code block, or the picture it describes once all of it is there. */
@Composable
private fun FenceBlock(code: AssistantMarkdown.Code, shape: Shape, writing: Boolean) {
    val kind = diagramKind(code.language).takeIf { !writing && code.text.isNotBlank() }
    if (kind == null) CodeBlock(code, shape) else DiagramBlock(kind, code.text, shape) { CodeBlock(code, shape) }
}

/** Code as an editor pane: the language and a copy button, line numbers, and tinted tokens. */
@Composable
private fun CodeBlock(code: AssistantMarkdown.Code, shape: Shape) {
    val editor = Ink.palette.code
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }
    val lines = remember(code.text) { code.text.lines().size }
    val tinted = remember(code.text, editor) {
        AssistantMarkdown.highlight(code.text, comment = SpanStyle(color = editor.comment, fontStyle = FontStyle.Italic),
            string = SpanStyle(color = editor.string), number = SpanStyle(color = editor.number), keyword = SpanStyle(color = editor.keyword, fontWeight = FontWeight.SemiBold))
    }
    val numbers = remember(lines) { (1..lines).joinToString("\n") }
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, lineHeight = 21.sp)
    Column(Modifier.fillMaxWidth().clip(shape).background(editor.back)) {
        DisableSelection { Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(code.language.ifEmpty { "code" }, style = InkType.Meta.copy(color = editor.dim, fontWeight = FontWeight.Medium), maxLines = 1, modifier = Modifier.weight(1f))
            Row(
                Modifier.heightIn(min = 40.dp).clip(CircleShape).clickable(role = Role.Button) {
                    clipboard.setText(AnnotatedString(code.text))
                    copied = true
                }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy, null, tint = editor.dim, modifier = Modifier.size(14.dp))
                Text(stringResource(if (copied) R.string.assistant_copied else R.string.assistant_copy), fontSize = 12.sp, color = editor.dim, modifier = Modifier.padding(start = 5.dp))
            }
        } }
        Row(Modifier.padding(top = 4.dp, bottom = 14.dp)) {
            if (lines > 1) Text(numbers, style = mono.copy(color = editor.gutter, textAlign = TextAlign.End), modifier = Modifier.padding(start = 16.dp, end = 12.dp))
            Text(tinted, style = mono.copy(color = editor.text), softWrap = false,
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = if (lines > 1) 0.dp else 16.dp, end = 16.dp))
        }
    }
}

/** A bare copy button beside an answer's time. */
@Composable
internal fun CopyIcon(text: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }
    val label = stringResource(if (copied) R.string.assistant_copied else R.string.assistant_copy)
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) {
            clipboard.setText(AnnotatedString(text))
            copied = true
        }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy, null, tint = if (copied) Ink.Green else Ink.Muted, modifier = Modifier.size(17.dp)) }
}

/** Hands an answer to another app, as text that reads well where no Markdown is drawn. */
@Composable
internal fun ShareIcon(text: String) {
    val context = LocalContext.current
    val label = stringResource(R.string.assistant_share)
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) {
            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, AssistantMarkdown.shared(text).ifEmpty { text }), null)) }
        }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Share, null, tint = Ink.Muted, modifier = Modifier.size(17.dp)) }
}

@Composable
internal fun CopyButton(text: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }
    PillButton(stringResource(if (copied) R.string.assistant_copied else R.string.assistant_copy), filled = false, icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy) {
        clipboard.setText(AnnotatedString(text))
        copied = true
    }
}

/** The newest characters of a streaming answer fade out towards the end, so each word arrives softly. */
private fun fadingTail(text: AnnotatedString, length: Int = 10): AnnotatedString {
    // The last two characters are the caret.
    val end = (text.length - 2).coerceAtLeast(0)
    val start = (end - length).coerceAtLeast(0)
    if (end <= start) return text
    return buildAnnotatedString {
        append(text)
        addStyle(
            SpanStyle(brush = Brush.horizontalGradient(listOf(Ink.Text, Ink.Text.copy(alpha = 0.6f), Ink.Text.copy(alpha = 0.2f)))),
            start, end,
        )
    }
}
