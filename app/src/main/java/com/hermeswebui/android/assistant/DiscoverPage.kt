package com.hermeswebui.android.assistant

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay

/** What is done on the pages of discover. */
internal class DiscoverActions(
    val onStart: (String, DiscoverKind, List<DiscoverPlace>, String) -> Unit = { _, _, _, _ -> },
    val onPlaces: (String) -> Unit = {},
    val onApprove: (String) -> Unit = {},
    val onRevise: (String, String) -> Unit = { _, _ -> },
    val onAgain: (String) -> Unit = {},
    val onStop: (String) -> Unit = {},
    val onSeen: (String) -> Unit = {},
    val onForget: (Discovery) -> Unit = {},
    val onLook: () -> Unit = {},
    /** Opens the chat it happened in. */
    val onTalk: (Discovery) -> Unit = {},
    val onShare: (Discovery) -> Unit = {},
    val onSource: (DiscoverSource) -> Unit = {},
    val onNoticeShown: () -> Unit = {},
)

private const val LIST = ""
private const val NEW = "+"

/** The two halves of discover: what a bot looks into, and what is kept to be read. */
@Composable
internal fun DiscoverHalves(later: Boolean, onPick: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp).clip(CircleShape).background(Ink.FillStrong).padding(4.dp).selectableGroup()) {
        listOf(false to R.string.discover_half, true to R.string.read_later).forEach { (half, label) ->
            val on = half == later
            Box(
                Modifier.weight(1f).clip(CircleShape).background(if (on) Ink.Raised else Color.Transparent).selectable(on, role = Role.Tab) { onPick(half) }.heightIn(min = 44.dp),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(label), style = InkType.Label.copy(fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) Ink.Text else Ink.Muted), maxLines = 1) }
        }
    }
}

/** What bots look into: plans that wait for a yes, what is being looked for, and what came of it. [halves] stands under the title. */
@Composable
internal fun DiscoverPage(view: DiscoverView, actions: DiscoverActions, people: RoutinePeople, halves: @Composable () -> Unit, home: @Composable (@Composable ColumnScope.() -> Unit) -> Unit) {
    var at by rememberSaveable { mutableStateOf(LIST) }
    var wish by rememberSaveable { mutableStateOf("") }
    val latest by rememberUpdatedState(actions)
    val busy = view.items.any { it.busy }
    WhileShown(busy) {
        while (busy) {
            latest.onLook()
            delay(4_000)
        }
    }
    BackHandler(enabled = at != LIST && at != NEW) { at = LIST }
    val calm = LocalCalmMotion.current
    AnimatedContent(at, transitionSpec = { Motion.page(deeper = targetState != LIST, calm) }, label = "discover") { where ->
        val found = view.items.firstOrNull { it.id == where }
        val item = kept(found, found != null)
        // Gone or begun anew: its page goes with it.
        LaunchedEffect(where, found == null) { if (where != LIST && where != NEW && found == null && at == where) at = LIST }
        when {
            where == LIST -> home { DiscoverList(view, actions, people, halves, onNew = { wish = it; at = NEW }) { at = it.id } }
            where == NEW -> LeafPage { DiscoverForm(wish, view, actions, people) { at = LIST } }
            item == null -> LeafPage { Loading() }
            else -> LeafPage { DiscoverOne(item, view.notice, actions, people) { at = LIST } }
        }
    }
}

@Composable
private fun ColumnScope.DiscoverList(view: DiscoverView, actions: DiscoverActions, people: RoutinePeople, halves: @Composable () -> Unit, onNew: (String) -> Unit, onOpen: (Discovery) -> Unit) {
    DockTitle(stringResource(R.string.dock_discover)) { HeadAction(Icons.Rounded.Add, stringResource(R.string.discover_new)) { onNew("") } }
    halves()
    Notice(view.notice, actions.onNoticeShown)
    val list = rememberLazyListState()
    val planned = view.items.filter { it.stage == DiscoverStage.PLANNED }
    val busy = view.items.filter { it.busy }
    val over = view.items.filter { it.stage == DiscoverStage.DONE || it.stage == DiscoverStage.FAILED }
    StayAtTop(list, listOf(planned, busy, over).indexOfFirst { it.isNotEmpty() } to planned.size)
    LazyColumn(state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = DOCK_ROOM), modifier = Modifier.fillMaxSize()) {
        if (view.items.isEmpty()) item(key = "empty") {
            Column(Modifier.fillMaxWidth().padding(top = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                HermesMark("discover", 84.dp)
                Text(stringResource(R.string.discover_empty_title), style = InkType.Title, modifier = Modifier.padding(top = 14.dp))
                Text(stringResource(R.string.discover_empty_detail), style = InkType.Label.copy(fontSize = 15.sp), modifier = Modifier.padding(top = 6.dp))
            }
            val ideas = listOf(R.string.discover_idea_1, R.string.discover_idea_2, R.string.discover_idea_3).map { stringResource(it) }
            Text(stringResource(R.string.discover_ideas), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 28.dp, bottom = 8.dp))
            Card { ideas.forEach { idea -> Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onNew(idea) }.heightIn(min = 56.dp).padding(start = 18.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) { Text(idea, style = InkType.Row, modifier = Modifier.weight(1f)); Chevron() } } }
        }
        part("planned", R.string.discover_planned, Ink.Accent, planned) { PlanCard(it, actions, people) { onOpen(it) } }
        part("busy", R.string.discover_busy, Ink.Green, busy) { Card { FoundRow(it, people) { onOpen(it) } } }
        part("over", R.string.discover_over, null, over) { Card { FoundRow(it, people) { onOpen(it) } } }
    }
}

private fun LazyListScope.part(key: String, title: Int, color: Color?, rows: List<Discovery>, row: @Composable (Discovery) -> Unit) {
    if (rows.isEmpty()) return
    item(key = "$key-title") {
        Row(Modifier.padding(start = 6.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (color != null) Box(Modifier.padding(end = 7.dp)) { StatusDot(color, blinking = false) }
            Text(stringResource(title), style = if (color == null) InkType.Label else InkType.Label.copy(color = color, fontWeight = FontWeight.SemiBold))
        }
    }
    items(rows.size, key = { rows[it].id }) { Box(Modifier.padding(bottom = 8.dp)) { row(rows[it]) } }
}

@Composable
private fun PlanCard(item: Discovery, actions: DiscoverActions, people: RoutinePeople, onOpen: () -> Unit) {
    Card {
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(18.dp)) {
            Text(stringResource(R.string.discover_plan_by, people.title(item.profile).orEmpty()), style = InkType.Label.copy(fontSize = 13.sp))
            Text(item.question, style = InkType.Title, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            Steps(item.plan, Modifier.padding(top = 10.dp))
            PlanButtons(item, actions, Modifier.padding(top = 14.dp))
        }
    }
}

@Composable
private fun Steps(plan: List<String>, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    plan.forEachIndexed { index, step ->
        Row {
            Text("${index + 1}", style = InkType.Body.copy(color = Ink.Muted), modifier = Modifier.padding(end = 12.dp))
            Text(step, style = InkType.Body)
        }
    }
}

@Composable
private fun PlanButtons(item: Discovery, actions: DiscoverActions, modifier: Modifier = Modifier) {
    var changing by rememberSaveable(item.id) { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(stringResource(R.string.discover_go), filled = true, modifier = Modifier.weight(1f)) { actions.onApprove(item.id) }
        PillButton(stringResource(R.string.routine_edit), filled = false, modifier = Modifier.weight(1f)) { changing = true }
    }
    if (changing) TextDialog(stringResource(R.string.discover_change), "", lines = 4, onDismiss = { changing = false }) { changing = false; actions.onRevise(item.id, it) }
}

@Composable
private fun whenOf(item: Discovery): String = RoutineWords.past(Instant.ofEpochMilli(item.since).atZone(ZoneId.systemDefault()), LocalDate.now())

@Composable
private fun FoundRow(item: Discovery, people: RoutinePeople, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(start = 18.dp, end = 12.dp, top = 13.dp, bottom = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!item.seen) Box(Modifier.padding(end = 7.dp)) { StatusDot(Ink.Accent, blinking = false) }
                Text(item.question, style = InkType.Row.copy(fontWeight = if (item.seen) FontWeight.Medium else FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            item.conclusion?.takeIf { item.stage == DiscoverStage.DONE }?.let { Text(it, style = InkType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
            if (item.stage == DiscoverStage.FAILED) Text(stringResource(R.string.discover_failed), style = InkType.Label.copy(color = Ink.Red), modifier = Modifier.padding(top = 2.dp))
            Text(
                listOfNotNull(
                    people.title(item.profile),
                    when (item.stage) {
                        DiscoverStage.PLANNING -> stringResource(R.string.discover_planning)
                        DiscoverStage.SEARCHING -> if (item.lookedAt > 0) stringResource(R.string.discover_looked, item.lookedAt) else stringResource(R.string.discover_starting)
                        DiscoverStage.DONE -> item.sources.size.takeIf { it > 0 }?.let { stringResource(R.string.discover_sources_count, it) }
                        else -> null
                    },
                    whenOf(item).takeUnless { item.busy },
                ).joinToString(" · "), style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
            )
        }
        Chevron()
    }
}

@Composable
private fun ColumnScope.DiscoverOne(item: Discovery, notice: String?, actions: DiscoverActions, people: RoutinePeople, onBack: () -> Unit) {
    val latest by rememberUpdatedState(actions)
    LaunchedEffect(item.id, item.stage) { latest.onSeen(item.id) }
    var forgetting by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.menu_back_cd), filled = true, onClick = onBack)
        Box(Modifier.weight(1f))
        if (item.busy) PillButton(stringResource(R.string.menu_cron_pause), filled = false) { actions.onStop(item.id) }
        else Box {
            var more by remember { mutableStateOf(false) }
            RoundIcon(Icons.Rounded.MoreHoriz, stringResource(R.string.chat_action_more), filled = true) { more = true }
            InkMenu(more, onDismiss = { more = false }) {
                if (item.stage == DiscoverStage.DONE) InkMenuRow(Icons.Rounded.Share, stringResource(R.string.discover_share)) { more = false; actions.onShare(item) }
                InkMenuRow(Icons.Rounded.DeleteOutline, stringResource(R.string.menu_cron_delete), danger = true) { more = false; forgetting = true }
            }
        }
    }
    Notice(notice, actions.onNoticeShown)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 24.dp)) {
        Text(item.question, style = InkType.Display.copy(fontSize = 23.sp, lineHeight = 31.sp))
        Text(
            listOfNotNull(people.title(item.profile), whenOf(item), item.sources.size.takeIf { it > 0 && item.stage == DiscoverStage.DONE }?.let { stringResource(R.string.discover_sources_count, it) }).joinToString(" · "),
            style = InkType.Label, modifier = Modifier.padding(top = 4.dp),
        )
        when (item.stage) {
            DiscoverStage.PLANNED -> {
                Card(Modifier.padding(top = 18.dp)) {
                    Column(Modifier.padding(18.dp)) {
                        Text(stringResource(R.string.discover_plan), style = InkType.Meta)
                        Steps(item.plan, Modifier.padding(top = 8.dp))
                    }
                }
                PlanButtons(item, actions, Modifier.padding(top = 16.dp))
            }
            DiscoverStage.DONE -> {
                item.conclusion?.let { conclusion ->
                    Card(Modifier.padding(top = 16.dp)) {
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(stringResource(R.string.discover_conclusion), style = InkType.Meta)
                            Text(conclusion, style = InkType.Body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                val body = remember(item.body, item.sources) { DiscoverTalk.linked(item.body.orEmpty(), item.sources) }
                if (body.isNotBlank()) Box(Modifier.padding(top = 16.dp)) { Answer(body, writing = false) }
                Text(stringResource(R.string.discover_sources), style = InkType.Title, modifier = Modifier.padding(top = 22.dp, bottom = 8.dp))
                if (item.sources.isEmpty()) Text(stringResource(R.string.discover_no_sources), style = InkType.Label)
                else Card {
                    item.sources.forEach { source ->
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { actions.onSource(source) }.heightIn(min = 58.dp).padding(start = 16.dp, end = 12.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${source.n}", style = InkType.Label.copy(color = Ink.Text, fontWeight = FontWeight.SemiBold), modifier = Modifier.clip(CircleShape).background(Ink.Fill).padding(horizontal = 9.dp, vertical = 3.dp))
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(source.title, style = InkType.Row, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(DiscoverTalk.host(source.url), style = InkType.Meta, maxLines = 1)
                            }
                            Chevron()
                        }
                    }
                }
            }
            DiscoverStage.FAILED -> {
                Text(stringResource(R.string.discover_failed), style = InkType.Row.copy(color = Ink.Red), modifier = Modifier.padding(top = 20.dp))
                Text(stringResource(R.string.discover_failed_detail), style = InkType.Label, modifier = Modifier.padding(top = 4.dp))
                PillButton(stringResource(R.string.discover_again), filled = true, modifier = Modifier.padding(top = 14.dp)) { actions.onAgain(item.id); if (item.plan.isEmpty()) onBack() }
            }
            else -> {
                val planning = item.stage == DiscoverStage.PLANNING
                Card(Modifier.padding(top = 18.dp)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Stage(stringResource(R.string.discover_stage_plan), item.plan.joinToString(", ").ifEmpty { null }, if (planning) null else true)
                        Stage(stringResource(R.string.discover_stage_look), if (item.lookedAt > 0) stringResource(R.string.discover_looked, item.lookedAt) else null, if (planning) false else null)
                        Stage(stringResource(R.string.discover_stage_write), stringResource(R.string.discover_stage_write_detail), false)
                    }
                }
                if (item.looked.isNotEmpty()) {
                    Text(stringResource(R.string.discover_just_looked), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp))
                    Card { Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { item.looked.forEach { Text(it, style = InkType.Body.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
                }
                Text(stringResource(R.string.discover_goes_on), style = InkType.Label, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 18.dp))
            }
        }
    }
    if (item.stage == DiscoverStage.DONE && item.chat != null) PillButton(
        stringResource(R.string.discover_talk), filled = true, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp).heightIn(min = 54.dp),
    ) { actions.onTalk(item) }
    if (forgetting) ConfirmDialog(stringResource(R.string.discover_delete_title), stringResource(R.string.discover_delete_body), stringResource(R.string.menu_cron_delete_confirm), onDismiss = { forgetting = false }, danger = true) {
        forgetting = false
        actions.onForget(item)
    }
}

/** One step on the way: [done], at work (null), or still to come. */
@Composable
private fun Stage(title: String, detail: String?, done: Boolean?) = Row {
    Box(
        Modifier.size(26.dp).clip(CircleShape).background(if (done == false) Color.Transparent else Ink.Green).border(1.5.dp, if (done == false) Ink.Faint else Ink.Green, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (done == true) Icon(Icons.Rounded.Check, null, tint = Ink.Raised, modifier = Modifier.size(16.dp))
        else if (done == null) StatusDot(Ink.Raised, blinking = true, 9.dp)
    }
    Column(Modifier.padding(start = 14.dp)) {
        Text(title, style = InkType.Row.copy(color = if (done == false) Ink.Muted else Ink.Text))
        if (detail != null) Text(detail, style = InkType.Label.copy(fontSize = 13.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

private val KINDS = listOf(Triple(DiscoverKind.EXPLAIN, R.string.discover_kind_explain, R.string.discover_kind_explain_detail), Triple(DiscoverKind.COMPARE, R.string.discover_kind_compare, R.string.discover_kind_compare_detail), Triple(DiscoverKind.CHECK, R.string.discover_kind_check, R.string.discover_kind_check_detail))

private fun labelOf(place: DiscoverPlace): Int = when (place) {
    DiscoverPlace.WEB -> R.string.discover_place_web
    DiscoverPlace.COMMUNITY -> R.string.discover_place_community
    DiscoverPlace.PAPERS -> R.string.discover_place_papers
    DiscoverPlace.X -> R.string.discover_place_x
    DiscoverPlace.VIDEO -> R.string.discover_place_video
    DiscoverPlace.BROWSER -> R.string.discover_place_browser
    DiscoverPlace.EGO -> R.string.discover_place_ego
}

@Composable
private fun ColumnScope.DiscoverForm(wish: String, view: DiscoverView, actions: DiscoverActions, people: RoutinePeople, onLeave: () -> Unit) {
    var question by rememberSaveable { mutableStateOf(wish) }
    var kind by rememberSaveable { mutableStateOf(DiscoverKind.EXPLAIN) }
    var picked by rememberSaveable { mutableStateOf(listOf(DiscoverPlace.WEB)) }
    var profile by rememberSaveable { mutableStateOf(people.of(null)?.name ?: people.bots.firstOrNull()?.name.orEmpty()) }
    var leaving by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(actions)
    LaunchedEffect(profile) { if (profile.isNotEmpty()) latest.onPlaces(profile) }
    val places = view.places[profile] ?: listOf(DiscoverPlace.WEB)
    // Another bot may not have what was picked for the one before.
    val asked = picked.filter { it in places }
    val leave = { if (question.isBlank() || question == wish) onLeave() else leaving = true }
    BackHandler(onBack = leave)
    val focus = LocalFocusManager.current
    PaneHeader(stringResource(R.string.discover_new), onBack = leave)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
        Heading(R.string.discover_question)
        val hint = stringResource(R.string.discover_question_hint)
        BasicTextField(
            question, { question = it.take(2_000) }, textStyle = InkType.Body, cursorBrush = SolidColor(Ink.Accent), minLines = 4, maxLines = 10,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        ) { words ->
            Box(Modifier.fillMaxWidth().clip(BlockShape).background(Ink.Raised).border(1.dp, Ink.Hairline, BlockShape).padding(horizontal = 18.dp, vertical = 14.dp)) {
                if (question.isEmpty()) Text(hint, style = InkType.Body.copy(color = Ink.Muted))
                words()
            }
        }
        Heading(R.string.discover_how)
        Choices { KINDS.forEach { (which, label, _) -> Pick(stringResource(label), kind == which) { kind = which } } }
        Text(stringResource(KINDS.first { it.first == kind }.third), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 8.dp))
        if (people.bots.size > 1) {
            Heading(R.string.discover_who)
            Choices { people.bots.forEach { bot -> Pick(bot.title, profile == bot.name) { profile = bot.name } } }
        }
        Heading(R.string.discover_where)
        Choices { places.forEach { place -> Pick(stringResource(labelOf(place)), place in asked, many = true) { picked = if (place in picked) picked - place else picked + place } } }
        val note = when {
            DiscoverPlace.BROWSER in asked && DiscoverPlace.EGO in asked -> R.string.discover_browsers_note
            DiscoverPlace.BROWSER in asked -> R.string.discover_browser_note
            DiscoverPlace.EGO in asked -> R.string.discover_ego_note
            else -> R.string.discover_where_note
        }
        Text(stringResource(note), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp))
    }
    Text(stringResource(R.string.discover_first_plan), style = InkType.Label.copy(fontSize = 13.sp), modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp))
    PillButton(
        stringResource(R.string.discover_make_plan), filled = true, enabled = question.isNotBlank() && asked.isNotEmpty() && profile.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp).heightIn(min = 54.dp),
    ) {
        focus.clearFocus()
        actions.onStart(question, kind, asked, profile)
        onLeave()
    }
    if (leaving) ConfirmDialog(stringResource(R.string.bot_unsaved_title), stringResource(R.string.routine_unsaved_body), stringResource(R.string.bot_unsaved_leave), onDismiss = { leaving = false }, danger = true) { leaving = false; onLeave() }
}
