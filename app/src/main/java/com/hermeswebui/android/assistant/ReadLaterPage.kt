package com.hermeswebui.android.assistant

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay

/** What is done on the pages of what is to be read. */
internal class ReadLaterActions(
    /** Reads the folder again; true for every file in it. */
    val onRefresh: (Boolean) -> Unit = {},
    val onStop: () -> Unit = {},
    val onLookAgain: () -> Unit = {},
    val onOpen: (ReadItem) -> Unit = {},
    val onRead: (ReadItem, Boolean) -> Unit = { _, _ -> },
    val onSave: (String, String?) -> Unit = { _, _ -> },
    /** Has a bot sum it up. */
    val onSum: (ReadItem) -> Unit = {},
    val onSource: (ReadItem) -> Unit = {},
    /** Hands a file that is no note to the phone. */
    val onFile: (ReadItem) -> Unit = {},
    /** Opens a new chat about it. */
    val onTalk: (ReadItem) -> Unit = {},
    val onLook: (String) -> Unit = {},
    val onLookedAway: () -> Unit = {},
    val onPick: (String) -> Unit = {},
    val onSums: (Boolean) -> Unit = {},
    val onBot: (String?) -> Unit = {},
    val onNoticeShown: () -> Unit = {},
)

private const val LIST = ""
private const val SETUP = "?"

/** What is to be read, with one of it or the settings on a page over the list. */
@Composable
internal fun ReadLaterPage(view: ReadLaterView, actions: ReadLaterActions, people: RoutinePeople, halves: @Composable () -> Unit = {}, home: @Composable (@Composable ColumnScope.() -> Unit) -> Unit) {
    var at by rememberSaveable { mutableStateOf(LIST) }
    val latest by rememberUpdatedState(actions)
    DisposableEffect(Unit) {
        latest.onRefresh(false)
        onDispose { latest.onStop() }
    }
    // A bot is at work on one of them: its file is looked at until it is filled in.
    val waits = view.asked.isNotEmpty()
    WhileShown(waits) {
        while (waits) {
            delay(8_000)
            latest.onLookAgain()
        }
    }
    BackHandler(enabled = at != LIST && view.looking == null) { at = LIST }
    val calm = LocalCalmMotion.current
    AnimatedContent(at, transitionSpec = { Motion.page(deeper = targetState != LIST, calm) }, label = "read later") { where ->
        val found = view.items.firstOrNull { it.path == where }
        val item = kept(found, found != null)
        when {
            where == LIST -> home { ReadList(view, actions, halves, onSetup = { at = SETUP }) { if (it.note) { latest.onOpen(it); at = it.path } else latest.onFile(it) } }
            where == SETUP -> LeafPage { ReadSetup(view, actions, people) { at = LIST } }
            item == null -> LeafPage {
                PaneHeader("", onBack = { at = LIST })
                Loading()
            }
            else -> LeafPage { ReadOne(item, item.path in view.asked, item.path in view.undone, view.notice, actions) { at = LIST } }
        }
    }
}

@Composable
private fun ColumnScope.ReadList(view: ReadLaterView, actions: ReadLaterActions, halves: @Composable () -> Unit, onSetup: () -> Unit, onOpen: (ReadItem) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    // How many minutes there are to read in; 0 is all of it.
    var spare by rememberSaveable { mutableStateOf(0) }
    DockTitle(stringResource(R.string.dock_discover)) {
        if (view.folder != null) {
            RoundIcon(Icons.Rounded.Tune, stringResource(R.string.read_setup), filled = true, onClick = onSetup)
            Box(Modifier.size(2.dp))
            RoundIcon(Icons.Rounded.Add, stringResource(R.string.read_add), filled = true) { adding = true }
        }
    }
    halves()
    Notice(view.notice, actions.onNoticeShown)
    if (view.folder == null) {
        EmptyState(stringResource(R.string.read_none_title), stringResource(R.string.read_folder_ask), stringResource(R.string.read_folder_pick), onSetup)
        return
    }
    val (read, unread) = view.items.filter { it.note }.partition { it.read }
    val files = view.items.filterNot { it.note }
    val shown = if (spare == 0) unread else unread.filter { it.minutes != null && it.minutes <= spare }
    val list = rememberLazyListState()
    StayAtTop(list, (unread.size > 2) to shown.firstOrNull()?.path)
    Pulled(view.loading, { actions.onRefresh(true) }) {
        when {
            view.items.isEmpty() && view.loading -> Column { Loading() }
            view.items.isEmpty() && view.failed -> EmptyState(stringResource(R.string.read_failed), stringResource(R.string.read_failed_detail), stringResource(R.string.assistant_action_retry_short), { actions.onRefresh(true) })
            view.items.isEmpty() -> EmptyState(stringResource(R.string.read_none_title), stringResource(R.string.read_none_detail), stringResource(R.string.read_add), { adding = true })
            else -> LazyColumn(state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = DOCK_ROOM), modifier = Modifier.fillMaxSize()) {
                if (view.failed) item(key = "failed") { RefreshStatusBanner(false, true, stringResource(R.string.read_failed)) }
                if (unread.size > 2) item(key = "time") {
                    Card {
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(stringResource(R.string.read_time), style = InkType.Row)
                            FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(5, 10, 30).forEach { minutes -> Choice(stringResource(R.string.read_minutes, minutes), spare == minutes, onFill = true) { spare = if (spare == minutes) 0 else minutes } }
                            }
                        }
                    }
                }
                rows("unread", R.string.read_unread, shown, view, onOpen)
                if (shown.isEmpty() && unread.isNotEmpty()) item(key = "too-long") { Text(stringResource(R.string.read_too_long), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 16.dp)) }
                rows("read", R.string.read_done, read, view, onOpen)
                rows("files", R.string.read_files, files, view, onOpen)
            }
        }
    }
    if (adding) AddDialog(onDismiss = { adding = false }) { link, title -> adding = false; actions.onSave(link, title) }
}

private fun LazyListScope.rows(key: String, title: Int, items: List<ReadItem>, view: ReadLaterView, onOpen: (ReadItem) -> Unit) {
    if (items.isEmpty()) return
    item(key = "$key-title") { Text(stringResource(title), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 16.dp, bottom = 2.dp)) }
    items(items.size, key = { items[it].path }, contentType = { "read" }) { index ->
        Card(Modifier.padding(top = 8.dp)) { ReadRow(items[index], items[index].path in view.asked, items[index].path in view.undone) { onOpen(items[index]) } }
    }
}

@Composable
private fun ReadRow(item: ReadItem, asked: Boolean, undone: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 13.dp)) {
        Text(item.title, style = InkType.Row.copy(color = if (item.read) Ink.Muted else Ink.Text), maxLines = 2, overflow = TextOverflow.Ellipsis)
        item.summary?.let { Text(it, style = InkType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
        if (undone) Text(stringResource(R.string.read_undone), style = InkType.Meta.copy(color = Ink.Red), modifier = Modifier.padding(top = 5.dp))
        if (asked) Asked(Modifier.padding(top = 5.dp)) else facts(item).takeIf { it.isNotEmpty() }?.let { Text(it, style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp)) }
    }
}

@Composable
private fun Asked(modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    StatusDot(Ink.Green, blinking = true)
    Text(stringResource(R.string.read_asked), style = InkType.Meta.copy(color = Ink.Green), modifier = Modifier.padding(start = 6.dp))
}

/** "6분 · clien.net · 어제" */
@Composable
private fun facts(item: ReadItem): String = listOfNotNull(
    item.minutes?.let { stringResource(R.string.read_minutes, it) }, item.host,
    item.saved?.let { saved ->
        val day = runCatching { LocalDate.parse(saved) }.getOrNull() ?: return@let null
        when (ChronoUnit.DAYS.between(day, LocalDate.now())) {
            0L -> stringResource(R.string.read_today)
            1L -> stringResource(R.string.read_yesterday)
            else -> if (day.year == LocalDate.now().year) "${day.monthValue}월 ${day.dayOfMonth}일" else "${day.year}년 ${day.monthValue}월"
        }
    },
).joinToString(" · ")

@Composable
private fun ColumnScope.ReadOne(item: ReadItem, asked: Boolean, undone: Boolean, notice: String?, actions: ReadLaterActions, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.menu_back_cd), filled = true, onClick = onBack)
        Box(Modifier.weight(1f))
        if (item.source != null) Box {
            var more by remember { mutableStateOf(false) }
            RoundIcon(Icons.Rounded.MoreHoriz, stringResource(R.string.chat_action_more), filled = true) { more = true }
            InkMenu(more, onDismiss = { more = false }) {
                InkMenuRow(Icons.Rounded.Refresh, stringResource(if (item.summary == null) R.string.read_sum else R.string.read_sum_again)) { more = false; actions.onSum(item) }
            }
        }
    }
    Notice(notice, actions.onNoticeShown)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 24.dp)) {
        Text(item.title, style = InkType.Display.copy(fontSize = 24.sp, lineHeight = 32.sp))
        facts(item).takeIf { it.isNotEmpty() }?.let { Text(it, style = InkType.Label, modifier = Modifier.padding(top = 4.dp)) }
        if (asked) Asked(Modifier.padding(top = 10.dp))
        item.summary?.let { summary ->
            Card(Modifier.padding(top = 16.dp)) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                    Text(stringResource(R.string.read_summary), style = InkType.Meta)
                    Text(summary, style = InkType.Body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        val text = item.text
        when {
            text == null -> LoadingIndicator(Modifier.padding(top = 20.dp))
            text.isNotBlank() -> Box(Modifier.padding(top = 16.dp)) { Answer(text, writing = false) }
            !asked && item.source != null -> {
                Text(stringResource(if (undone) R.string.read_undone else R.string.read_no_sum), style = InkType.Label, modifier = Modifier.padding(top = 20.dp))
                PillButton(stringResource(R.string.read_sum), filled = false, modifier = Modifier.padding(top = 10.dp)) { actions.onSum(item) }
            }
        }
        if (text != null) PillButton(stringResource(R.string.read_talk), filled = false, modifier = Modifier.padding(top = 20.dp)) { actions.onTalk(item) }
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (item.source != null) PillButton(stringResource(R.string.read_source), filled = false, modifier = Modifier.weight(1f)) { actions.onSource(item) }
        PillButton(stringResource(if (item.read) R.string.read_unmark else R.string.read_mark), filled = !item.read, modifier = Modifier.weight(1f)) {
            actions.onRead(item, !item.read)
            if (!item.read) onBack()
        }
    }
}

@Composable
private fun AddDialog(onDismiss: () -> Unit, onSave: (String, String?) -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    val found = remember(words) { ReadNote.linkIn(if ("://" in words || '.' !in words) words else "https://" + words.trim()) }
    InkDialog(onDismiss) {
        Text(stringResource(R.string.read_add), style = InkType.Title)
        InkField(words, { words = it.take(4_000) }, null, hint = stringResource(R.string.read_link_hint), note = stringResource(R.string.read_link_note), keyboard = KeyboardType.Uri)
        DialogButtons(stringResource(R.string.menu_cron_edit_schedule_save), found != null, onDismiss) { found?.let { onSave(it.first, it.second) } }
    }
}

@Composable
private fun ColumnScope.ReadSetup(view: ReadLaterView, actions: ReadLaterActions, people: RoutinePeople, onLeave: () -> Unit) {
    val looking = view.looking
    // While a folder is looked for, back goes one folder up and then out of it.
    val up = looking?.path?.takeIf { '/' in it.trimEnd('/') }?.substringBeforeLast('/')?.ifEmpty { "/" }
    BackHandler(enabled = looking != null) { actions.onLookedAway() }
    PaneHeader(stringResource(if (looking != null) R.string.read_folder_pick else R.string.read_setup), onBack = { if (looking != null) actions.onLookedAway() else onLeave() })
    if (looking != null) {
        Text(looking.path, style = InkType.Label, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (up != null && looking.path != "/") item(key = "..") { Card { InkRow(Icons.Rounded.Folder, stringResource(R.string.read_folder_up), onClick = { actions.onLook(up) }) } }
            items(looking.folders.size, key = { looking.folders[it] }) { index ->
                val folder = looking.folders[index]
                Card(Modifier.padding(top = 8.dp)) { InkRow(Icons.Rounded.Folder, folder.substringAfterLast('/'), onClick = { actions.onLook(folder) }) { Chevron() } }
            }
        }
        if (view.lookFailed) Text(stringResource(R.string.read_folder_failed), style = InkType.Label.copy(color = Ink.Red), modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp))
        Text(if (looking.notes == 0) stringResource(R.string.read_folder_empty) else stringResource(R.string.read_folder_notes, looking.notes), style = InkType.Label, modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp))
        PillButton(stringResource(R.string.read_folder_here), filled = true, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 14.dp).heightIn(min = 54.dp)) { actions.onPick(looking.path); onLeave() }
        return
    }
    var typed by rememberSaveable(view.folder) { mutableStateOf(view.folder.orEmpty()) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        Text(stringResource(R.string.read_folder), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 8.dp))
        InkField(typed, { typed = it.take(1_000) }, null, hint = stringResource(R.string.read_folder_hint), note = stringResource(R.string.read_folder_note), onFill = true, keyboard = KeyboardType.Uri)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.read_folder_look), filled = false, modifier = Modifier.weight(1f)) { actions.onLook(view.folder ?: "~") }
            PillButton(stringResource(R.string.menu_cron_edit_schedule_save), filled = true, modifier = Modifier.weight(1f), enabled = typed.isNotBlank() && typed.trim().trimEnd('/') != view.folder) { actions.onPick(typed); onLeave() }
        }
        if (view.lookFailed) Text(stringResource(R.string.read_folder_failed), style = InkType.Label.copy(color = Ink.Red), modifier = Modifier.padding(start = 6.dp, top = 10.dp))
        Card(Modifier.padding(top = 22.dp)) {
            ToggleRow(stringResource(R.string.read_sums), stringResource(R.string.read_sums_detail), view.sums, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), actions.onSums)
        }
        if (people.bots.size > 1) {
            Text(stringResource(R.string.read_bot), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 20.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                people.bots.forEach { bot -> Pick(bot.title, if (view.bot == null) bot.own else view.bot == bot.name) { actions.onBot(bot.name.takeUnless { bot.own }) } }
            }
        }
    }
}
