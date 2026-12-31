package com.hermeswebui.android.assistant

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class KanbanActions(
    val onShow: (String) -> Unit = {},
    /** Looks again; true when it is only the regular look while the board is on screen. */
    val onRefresh: (Boolean) -> Unit = {},
    val onOpenCard: (String) -> Unit = {},
    val onCloseCard: () -> Unit = {},
    val onReadCard: () -> Unit = {},
    val onAdd: (title: String, body: String, assignee: String?, column: KanbanColumn, made: () -> Unit) -> Unit = { _, _, _, _, _ -> },
    val onMove: (KanbanCard, KanbanColumn, note: String) -> Unit = { _, _, _ -> },
    val onAssign: (KanbanCard, String?) -> Unit = { _, _ -> },
    val onWrite: (KanbanCard, String, String) -> Unit = { _, _, _ -> },
    val onPriority: (KanbanCard, Int) -> Unit = { _, _ -> },
    val onComment: (KanbanCard, String, () -> Unit) -> Unit = { _, _, _ -> },
    val onDelete: (KanbanCard) -> Unit = {},
    val onNoticeShown: () -> Unit = {},
)

/** Who has a card, by the names and pictures the bots have everywhere in the app. */
internal class KanbanPeople(val bots: List<ProfileRow>, val avatar: (String) -> ImageBitmap?) {
    fun name(profile: String): String = bots.firstOrNull { it.name == profile }?.title ?: profile

    fun seed(profile: String): String? = profile.takeUnless { name -> bots.any { it.name == name && it.own } }
}

internal fun kanbanColumnName(column: KanbanColumn): Int = when (column) {
    KanbanColumn.TRIAGE -> R.string.kanban_triage
    KanbanColumn.TODO -> R.string.kanban_todo
    KanbanColumn.SCHEDULED -> R.string.kanban_scheduled
    KanbanColumn.READY -> R.string.kanban_ready
    KanbanColumn.RUNNING -> R.string.kanban_running
    KanbanColumn.BLOCKED -> R.string.kanban_blocked
    KanbanColumn.REVIEW -> R.string.kanban_review
    KanbanColumn.DONE -> R.string.kanban_done
}

/** The column a board opens on: where something happens or waits for the user, before what is only planned. */
internal fun kanbanFirstColumn(cards: List<KanbanCard>): KanbanColumn =
    listOf(KanbanColumn.RUNNING, KanbanColumn.REVIEW, KanbanColumn.BLOCKED, KanbanColumn.READY, KanbanColumn.TODO, KanbanColumn.TRIAGE, KanbanColumn.SCHEDULED, KanbanColumn.DONE)
        .firstOrNull { column -> cards.any { it.column == column } } ?: KanbanColumn.TODO

/** The board, one column to a page, and a card over it when one is opened. [only] is the bot whose cards are shown first. */
@Composable
internal fun ColumnScope.KanbanPage(view: KanbanView, people: KanbanPeople, only: String?, onBack: () -> Unit, actions: KanbanActions) {
    val calm = LocalCalmMotion.current
    WhileShown(view.board) {
        while (true) {
            delay(LOOK_MS)
            actions.onRefresh(true)
            actions.onReadCard()
        }
    }
    BackHandler(enabled = view.opened != null) { actions.onCloseCard() }
    AnimatedContent(
        view.opened != null,
        transitionSpec = { Motion.page(deeper = targetState, calm) },
        label = "card", modifier = Modifier.weight(1f),
    ) { card ->
        Column(Modifier.fillMaxSize().background(Ink.Canvas)) { if (card) CardPage(kept(view, view.opened != null), people, actions) else BoardPage(view, people, only, onBack, actions) }
    }
}

@Composable
private fun ColumnScope.BoardPage(view: KanbanView, people: KanbanPeople, only: String?, onBack: () -> Unit, actions: KanbanActions) {
    var mine by rememberSaveable(only) { mutableStateOf(only != null) }
    var adding by remember { mutableStateOf(false) }
    var boards by remember { mutableStateOf(false) }
    var acting by remember { mutableStateOf<KanbanCard?>(null) }
    val board = view.boards.firstOrNull { it.slug == view.board }
    PaneHeader(stringResource(R.string.kanban_title), onBack = onBack) {
        RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd)) { actions.onRefresh(false) }
        if (view.board != null) RoundIcon(Icons.Rounded.Add, stringResource(R.string.kanban_add), filled = true) { adding = true }
    }
    Notice(view.notice, actions.onNoticeShown)
    if (view.missing) return EmptyState(stringResource(R.string.kanban_missing), stringResource(R.string.kanban_missing_detail))
    val cards = remember(view.cards, mine, only) { if (mine && only != null) view.cards.filter { it.assignee == only } else view.cards }
    if (view.boards.size > 1 || only != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (view.boards.size > 1) Box {
            RowPill(board?.name ?: stringResource(R.string.kanban_board), Icons.Rounded.KeyboardArrowDown) { boards = true }
            InkMenu(boards, onDismiss = { boards = false }) {
                view.boards.forEach { InkMenuRow(if (it.slug == view.board) Icons.Rounded.Check else Icons.Rounded.ViewKanban, "${it.name} · ${it.total}") { boards = false; actions.onShow(it.slug) } }
            }
        }
        if (only != null) {
            Choice(people.name(only), mine) { mine = true }
            Choice(stringResource(R.string.kanban_everyone), !mine) { mine = false }
        }
    }
    when {
        !view.read && view.failed -> EmptyState(stringResource(R.string.menu_load_failed), actionLabel = stringResource(R.string.assistant_action_retry_short), onAction = { actions.onRefresh(false) })
        !view.read -> Loading()
        else -> {
            RefreshStatusBanner(loading = view.loading, failed = view.failed, failureText = stringResource(R.string.menu_refresh_failed))
            val columns = KanbanColumn.entries
            val pager = rememberPagerState(initialPage = columns.indexOf(remember { kanbanFirstColumn(cards) })) { columns.size }
            val scope = rememberCoroutineScope()
            val calm = LocalCalmMotion.current
            val chips = rememberScrollState()
            val counts = remember(cards) { cards.groupingBy { it.column }.eachCount() }
            val inSight = remember { columns.map { androidx.compose.foundation.relocation.BringIntoViewRequester() } }
            LaunchedEffect(pager.targetPage) { inSight[pager.targetPage].bringIntoView() }
            Row(Modifier.fillMaxWidth().horizontalScroll(chips).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                columns.forEachIndexed { index, column ->
                    val count = counts[column] ?: 0
                    Box(Modifier.bringIntoViewRequester(inSight[index])) {
                        Choice(stringResource(kanbanColumnName(column)) + if (count > 0) "  $count" else "", index == pager.targetPage) { scope.launch { pager.glideTo(index, calm) } }
                    }
                }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), flingBehavior = Motion.paging(pager), key = { columns[it].key }) { page ->
                val rows = remember(cards, page) { cards.filter { it.column == columns[page] } }
                if (rows.isEmpty()) Box(Modifier.fillMaxSize().padding(top = 64.dp), contentAlignment = Alignment.TopCenter) { Text(stringResource(R.string.kanban_column_empty), style = InkType.Label) }
                else LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
                    items(rows, key = { it.id }) { card -> CardRow(card, card.id in view.saving, people, onAct = { acting = card }) { actions.onOpenCard(card.id) } }
                }
            }
        }
    }
    if (adding) NewCard(view, people, only, onDismiss = { adding = false }) { title, body, assignee, column -> actions.onAdd(title, body, assignee, column) { adding = false } }
    acting?.let { card -> MoveSheet(card, onDismiss = { acting = null }) { to, note -> acting = null; actions.onMove(card, to, note) } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardRow(card: KanbanCard, saving: Boolean, people: KanbanPeople, onAct: () -> Unit, onOpen: () -> Unit) {
    val move = stringResource(R.string.kanban_move)
    Column(
        Modifier.fillMaxWidth().clip(BlockShape).background(Ink.Fill).combinedClickable(role = Role.Button, onLongClickLabel = move, onLongClick = onAct, onClick = onOpen)
            .alpha(if (saving) 0.5f else 1f).padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 13.dp),
    ) {
        Text(card.title, style = InkType.Row, maxLines = 3, overflow = TextOverflow.Ellipsis)
        card.text?.let { text -> Text(remember(text) { AssistantMarkdown.plain(text) }, style = InkType.Label.copy(fontSize = 13.5.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp)) }
        Row(Modifier.padding(top = 10.dp).heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (card.assignee != null) Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically) {
                BotAvatar(people.avatar(card.assignee), 24.dp, seed = people.seed(card.assignee), working = card.column == KanbanColumn.RUNNING)
                Text(people.name(card.assignee), style = InkType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 7.dp))
            } else Text(stringResource(R.string.kanban_nobody), style = InkType.Label, modifier = Modifier.weight(1f, fill = false))
            card.runningSince?.let { Text(stringResource(R.string.kanban_running_for, elapsed(it)), style = InkType.Meta) }
            if (card.priority != 0) Fact(Icons.Rounded.Flag, "${card.priority}")
            if (card.parts > 0) Fact(Icons.Rounded.Check, "${card.done}/${card.parts}")
            if (card.comments > 0) Fact(Icons.Rounded.ChatBubbleOutline, "${card.comments}")
            if (card.warnings > 0) Icon(Icons.Rounded.ErrorOutline, stringResource(R.string.kanban_warning), tint = Ink.Red, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
private fun Fact(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, tint = Ink.Muted, modifier = Modifier.size(14.dp))
    Text(text, style = InkType.Meta, modifier = Modifier.padding(start = 3.dp))
}

/** "3분", "2시간 5분": how long ago [from], in Unix seconds, was. */
@Composable
private fun elapsed(from: Long): String {
    val minutes = ((System.currentTimeMillis() / 1000 - from) / 60).coerceAtLeast(0)
    return if (minutes < 60) stringResource(R.string.kanban_minutes, minutes.toInt()) else stringResource(R.string.kanban_hours, (minutes / 60).toInt(), (minutes % 60).toInt())
}

@Composable
private fun MoveSheet(card: KanbanCard, onDismiss: () -> Unit, onMove: (KanbanColumn, String) -> Unit) {
    // How it was finished, or what it waits for, is worth a line; the bots read it.
    var noting by remember { mutableStateOf<KanbanColumn?>(null) }
    noting?.let { to ->
        var note by rememberSaveable { mutableStateOf("") }
        InkDialog(onDismiss) {
            Text(stringResource(R.string.kanban_move_to, stringResource(kanbanColumnName(to))), style = InkType.Title)
            Field(note, { note = it.take(4_000) }, stringResource(when (to) { KanbanColumn.BLOCKED -> R.string.kanban_note_blocked; KanbanColumn.REVIEW -> R.string.kanban_note_review; else -> R.string.kanban_note_done }), lines = 5)
            DialogButtons(stringResource(R.string.kanban_move), true, onDismiss) { onMove(to, note) }
        }
        return
    }
    InkSheet(onDismiss) {
        Text(card.title, style = InkType.Title, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
        Text(stringResource(R.string.kanban_move_from, stringResource(kanbanColumnName(card.column))), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 2.dp, bottom = 12.dp))
        // On its side a phone is too low for all of them.
        InkGroup(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { card.column.moves.forEach { to -> InkRow(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(kanbanColumnName(to)), onClick = { if (to == KanbanColumn.DONE || to == KanbanColumn.BLOCKED || to == KanbanColumn.REVIEW) noting = to else onMove(to, "") }) } }
    }
}

@Composable
private fun PeopleSheet(title: String, chosen: String?, view: KanbanView, people: KanbanPeople, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    // Every bot of the server, and whoever else already has cards here.
    val names = remember(people.bots, view.assignees) { (people.bots.map { it.name } + view.assignees).distinct() }
    InkSheet(onDismiss) {
        Text(title, style = InkType.Title, modifier = Modifier.padding(start = 6.dp, bottom = 12.dp))
        LazyColumn(Modifier.heightIn(max = 440.dp).clip(BlockShape).background(Ink.Fill)) {
            item(key = "nobody") { PersonRow(stringResource(R.string.kanban_nobody), chosen == null, { Icon(Icons.Rounded.PersonOutline, null, tint = Ink.Muted, modifier = Modifier.size(24.dp)) }) { onPick(null) } }
            items(names, key = { "bot-$it" }) { name -> PersonRow(people.name(name), name == chosen, { BotAvatar(people.avatar(name), 38.dp, seed = people.seed(name)) }) { onPick(name) } }
        }
    }
}

@Composable
private fun PersonRow(name: String, chosen: Boolean, face: @Composable () -> Unit, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { face() }
        Text(name, style = InkType.Row, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).weight(1f))
        if (chosen) Icon(Icons.Rounded.Check, stringResource(R.string.chat_selected), tint = Ink.Text, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun NewCard(view: KanbanView, people: KanbanPeople, only: String?, onDismiss: () -> Unit, onAdd: (String, String, String?, KanbanColumn) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var assignee by rememberSaveable { mutableStateOf(only) }
    var later by rememberSaveable { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val saving = KanbanView.NEW in view.saving
    InkDialog(onDismiss) {
        Text(stringResource(R.string.kanban_add), style = InkType.Title)
        Field(title, { title = it.take(300) }, stringResource(R.string.kanban_card_title))
        Field(body, { body = it.take(20_000) }, stringResource(R.string.kanban_card_body), lines = 6)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice(stringResource(R.string.kanban_ready), !later) { later = false }
            Choice(stringResource(R.string.kanban_triage), later) { later = true }
        }
        RowPill(assignee?.let(people::name) ?: stringResource(R.string.kanban_nobody), Icons.Rounded.PersonOutline) { picking = true }
        Text(stringResource(if (later) R.string.kanban_add_later else if (assignee != null) R.string.kanban_add_starts else R.string.kanban_add_waits), style = InkType.Meta)
        DialogButtons(stringResource(if (saving) R.string.bot_saving else R.string.bot_mcp_add_confirm), title.isNotBlank() && !saving, onDismiss) {
            onAdd(title, body, assignee, if (later) KanbanColumn.TRIAGE else KanbanColumn.READY)
        }
    }
    if (picking) PeopleSheet(stringResource(R.string.kanban_assignee), assignee, view, people, onDismiss = { picking = false }) { picking = false; assignee = it }
}

@Composable
private fun ColumnScope.CardPage(view: KanbanView, people: KanbanPeople, actions: KanbanActions) {
    val detail = view.detail
    // Until it is read, the card shows what the board knew of it.
    val card = detail?.card ?: view.cards.firstOrNull { it.id == view.opened }
    var moving by remember(view.opened) { mutableStateOf(false) }
    var picking by remember(view.opened) { mutableStateOf(false) }
    var editing by remember(view.opened) { mutableStateOf(false) }
    var deleting by remember(view.opened) { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    PaneHeader(stringResource(R.string.kanban_card), onBack = actions.onCloseCard) {
        if (card != null) Box {
            RoundIcon(Icons.Rounded.MoreHoriz, stringResource(R.string.chat_action_more)) { more = true }
            InkMenu(more, onDismiss = { more = false }) {
                if (detail != null) InkMenuRow(Icons.Rounded.Edit, stringResource(R.string.kanban_edit)) { more = false; editing = true }
                InkMenuRow(Icons.Rounded.DeleteOutline, stringResource(R.string.kanban_delete), danger = true) { more = false; deleting = true }
            }
        }
    }
    Notice(view.notice, actions.onNoticeShown)
    if (card == null) return if (view.detailFailed) EmptyState(stringResource(R.string.menu_load_failed), actionLabel = stringResource(R.string.assistant_action_retry_short), onAction = actions.onReadCard) else Loading()
    val saving = card.id in view.saving
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 20.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
        item(key = "title") { Text(card.title, style = InkType.Display.copy(fontSize = 21.sp, lineHeight = 29.sp), modifier = Modifier.padding(horizontal = 6.dp)) }
        item(key = "facts") {
            InkGroup(Modifier.padding(top = 14.dp).alpha(if (saving) 0.6f else 1f)) {
                ValueRow(Icons.Rounded.ViewKanban, stringResource(R.string.kanban_state), stringResource(kanbanColumnName(card.column)), card.runningSince?.let { stringResource(R.string.kanban_running_for, elapsed(it)) }) { moving = true }
                ValueRow(Icons.Rounded.PersonOutline, stringResource(R.string.kanban_assignee), card.assignee?.let(people::name) ?: stringResource(R.string.kanban_nobody)) { picking = true }
                Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Flag, null, tint = Ink.Text, modifier = Modifier.size(22.dp))
                    Text(stringResource(R.string.kanban_priority), style = InkType.Row, modifier = Modifier.padding(start = 16.dp).weight(1f))
                    StepButton("−", stringResource(R.string.kanban_priority_down)) { if (!saving) actions.onPriority(card, card.priority - 1) }
                    Text("${card.priority}", style = InkType.Row, modifier = Modifier.padding(horizontal = 6.dp))
                    StepButton("+", stringResource(R.string.kanban_priority_up)) { if (!saving) actions.onPriority(card, card.priority + 1) }
                }
            }
        }
        if (detail == null) {
            item(key = "reading") { Box(Modifier.padding(horizontal = 6.dp, vertical = 20.dp)) { if (view.detailFailed) Text(stringResource(R.string.menu_load_failed), style = InkType.Label.copy(color = Ink.Red)) else LoadingIndicator() } }
            return@LazyColumn
        }
        // The bot whose files these texts name; the server's own where the card has none.
        val worker = card.assignee ?: detail.runs.firstNotNullOfOrNull { it.profile } ?: people.bots.firstOrNull { it.own }?.name ?: "default"
        if (detail.body.isNotBlank()) item(key = "body") { Box(Modifier.padding(top = 16.dp)) { FilesOf(worker) { Answer(detail.body, writing = false) } } }
        val result = detail.result ?: detail.runs.firstNotNullOfOrNull { it.summary }
        if (!result.isNullOrBlank()) {
            item(key = "result-title") { SectionTitle(stringResource(R.string.kanban_result), null, Modifier.padding(start = 6.dp, top = 14.dp)) }
            item(key = "result") { FilesOf(worker) { Answer(result, writing = false) } }
        }
        if (detail.linked.isNotEmpty()) {
            item(key = "linked-title") { SectionTitle(stringResource(R.string.kanban_linked), null, Modifier.padding(start = 6.dp, top = 14.dp)) }
            item(key = "linked") { InkGroup { detail.linked.forEach { (title, column) -> InkFact(title, column?.let { stringResource(kanbanColumnName(it)) }) } } }
        }
        if (detail.runs.isNotEmpty()) {
            item(key = "runs-title") { SectionTitle(stringResource(R.string.kanban_runs), "${detail.runs.size}", Modifier.padding(start = 6.dp, top = 14.dp)) }
            item(key = "runs") {
                val strings = rememberStringResolver()
                InkGroup { detail.runs.take(RUNS).forEach { run -> InkFact(run.profile?.let(people::name) ?: stringResource(R.string.kanban_nobody), runState(run.state), listOfNotNull(ago(run.from.toDouble(), strings).takeIf { run.from > 0 }, run.error?.lineSequence()?.firstOrNull()).joinToString(" · ")) } }
            }
        }
        item(key = "notes-title") { SectionTitle(stringResource(R.string.kanban_comments), detail.notes.size.takeIf { it > 0 }?.toString(), Modifier.padding(start = 6.dp, top = 14.dp)) }
        if (detail.notes.isEmpty()) item(key = "no-notes") { Text(stringResource(R.string.kanban_no_comments), style = InkType.Label, modifier = Modifier.padding(horizontal = 6.dp)) }
        itemsIndexed(detail.notes, key = { index, _ -> "note-$index" }) { _, note ->
            val strings = rememberStringResolver()
            Column(Modifier.padding(bottom = 12.dp)) {
                Row(Modifier.padding(start = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(people.name(note.author), style = InkType.Label.copy(fontWeight = FontWeight.SemiBold, color = Ink.Text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (note.at > 0) Text(ago(note.at.toDouble(), strings), style = InkType.Meta, modifier = Modifier.padding(start = 8.dp))
                }
                FilesOf(note.author.takeIf { name -> people.bots.any { it.name == name } } ?: worker) { Answer(note.text, writing = false) }
            }
        }
    }
    CommentField(card, saving, actions)
    if (moving) MoveSheet(card, onDismiss = { moving = false }) { to, note -> moving = false; actions.onMove(card, to, note) }
    if (picking) PeopleSheet(stringResource(R.string.kanban_assignee), card.assignee, view, people, onDismiss = { picking = false }) { picking = false; actions.onAssign(card, it) }
    if (editing && detail != null) EditCard(card.title, detail.body, onDismiss = { editing = false }) { title, body -> editing = false; actions.onWrite(card, title, body) }
    if (deleting) ConfirmDialog(stringResource(R.string.kanban_delete_title), stringResource(R.string.kanban_delete_body, card.title), stringResource(R.string.kanban_delete), onDismiss = { deleting = false }, danger = true) {
        deleting = false
        actions.onDelete(card)
    }
}

@Composable
private fun runState(state: String): String = when (state) {
    "completed", "done", "success" -> stringResource(R.string.kanban_run_done)
    "running", "claimed" -> stringResource(R.string.kanban_running)
    "blocked" -> stringResource(R.string.kanban_blocked)
    "reclaimed" -> stringResource(R.string.kanban_run_taken)
    "crashed", "failed", "timed_out", "timeout", "spawn_failed" -> stringResource(R.string.kanban_run_failed)
    else -> state.replace('_', ' ')
}

@Composable
private fun StepButton(sign: String, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) { Text(sign, style = InkType.Title) }
}

@Composable
private fun EditCard(title: String, body: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(title) }
    var text by rememberSaveable { mutableStateOf(body) }
    InkDialog(onDismiss) {
        Text(stringResource(R.string.kanban_edit), style = InkType.Title)
        Field(name, { name = it.take(300) }, stringResource(R.string.kanban_card_title))
        Field(text, { text = it.take(20_000) }, stringResource(R.string.kanban_card_body), lines = 10)
        DialogButtons(stringResource(R.string.menu_cron_edit_schedule_save), name.isNotBlank() && (name.trim() != title || text.trim() != body.trim()), onDismiss) { onSave(name, text) }
    }
}

@Composable
private fun CommentField(card: KanbanCard, saving: Boolean, actions: KanbanActions) {
    var text by rememberSaveable(card.id) { mutableStateOf("") }
    val latest by rememberUpdatedState(text)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f)) { Field(text, { text = it.take(8_000) }, stringResource(R.string.kanban_comment_hint), lines = 5, short = true) }
        val ready = text.isNotBlank() && !saving
        Box(Modifier.padding(start = 4.dp).alpha(if (ready) 1f else 0.4f)) {
            RoundIcon(Icons.Rounded.ArrowUpward, stringResource(R.string.kanban_comment_send), primary = true) {
                val sent = text
                // What was typed while it was on its way is not cleared with it.
                if (ready) actions.onComment(card, sent) { if (latest == sent) text = "" }
            }
        }
    }
}

/** How often a board on screen is looked at again. */
private const val LOOK_MS = 15_000L
private const val RUNS = 10
