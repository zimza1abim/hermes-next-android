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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay

/** What is done on the routines' pages. */
internal class RoutineActions(
    /** Makes a routine, or changes the one given; what is said back is why it did not work, or null. */
    val onSave: (RoutineDraft, CronJob?, (String?) -> Unit) -> Unit = { _, _, _ -> },
    val onRing: (CronJob, Boolean) -> Unit = { _, _ -> },
    val onResult: (RoutineResult) -> Unit = {},
    val onRun: (CronJob, CronRun) -> Unit = { _, _ -> },
    /** Opens a new chat with the routine's bot and what went wrong in its field. */
    val onRepair: (CronJob) -> Unit = {},
)

/** The bots a routine can belong to. One without a bot's name is the server's own bot's. */
internal class RoutinePeople(val bots: List<ProfileRow>, val avatar: (String) -> androidx.compose.ui.graphics.ImageBitmap?) {
    fun of(profile: String?): ProfileRow? = bots.firstOrNull { if (profile == null) it.own else it.name == profile }
    fun title(profile: String?): String? = of(profile)?.title ?: profile
}

private const val LIST = ""
private const val NEW = "+"

/**
 * The routines: what came of them, what is still to come, and one of them or a new one on a page over it. [only] is
 * the bot whose routines these are, null for everybody's. [home] draws the page the list is on.
 */
@Composable
internal fun RoutinesPage(
    view: MenuView, actions: MenuActions, routines: RoutineActions, people: RoutinePeople,
    only: String?, home: @Composable (@Composable ColumnScope.() -> Unit) -> Unit, onBack: (() -> Unit)?,
) {
    // The page over the list: a routine by its key, a new one, or none; and whether the routine is being changed.
    var at by rememberSaveable { mutableStateOf(LIST) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val own = people.bots.firstOrNull { it.own }?.name
    val jobs = remember(view.cron.rows, only, own) { if (only == null) view.cron.rows else view.cron.rows.filter { it.profile == only || (it.profile == null && own == only) } }
    val results = remember(view.results, only, own) { view.results.filter { only == null || it.profile == only || (it.profile == null && own == only) } }
    fun key(job: CronJob) = RoutineAlerts.key(job.id, job.profile)
    BackHandler(enabled = at != LIST && !editing) { at = LIST }
    val calm = LocalCalmMotion.current
    val step = Triple(at, editing, if (at == LIST) 0 else if (editing || at == NEW) 2 else 1)
    AnimatedContent(step, transitionSpec = { Motion.page(deeper = targetState.third >= initialState.third, calm) }, label = "routines") { (where, edits, _) ->
        // The one that is open stays as it was last seen while its page leaves, also when it was deleted.
        val found = jobs.firstOrNull { key(it) == where }
        val job = kept(found, found != null)
        LaunchedEffect(where, found == null, view.cron.loading) {
            if (where != LIST && where != NEW && found == null && !view.cron.loading && !view.cron.failed && at == where) {
                at = LIST
                editing = false
            }
        }
        when {
            where == LIST -> home { RoutineList(view, jobs, results, actions, routines, people, only, onBack, onNew = { at = NEW }) { at = key(it) } }
            where == NEW -> LeafPage { RoutineForm(null, people, only, routines, onLeave = { at = LIST }) }
            job == null -> LeafPage { Loading() }
            edits -> LeafPage { RoutineForm(job, people, only, routines, onLeave = { editing = false }) }
            else -> LeafPage { RoutineDetail(job, view, actions, routines, people, onBack = { at = LIST }, onEdit = { editing = true }) }
        }
    }
}

@Composable
private fun ColumnScope.RoutineList(
    view: MenuView, jobs: List<CronJob>, results: List<RoutineResult>, actions: MenuActions, routines: RoutineActions, people: RoutinePeople,
    only: String?, onBack: (() -> Unit)?, onNew: () -> Unit, onOpen: (CronJob) -> Unit,
) {
    val new = stringResource(R.string.menu_cron_action_new)
    if (onBack == null) DockTitle(stringResource(R.string.menu_cron_title)) { HeadAction(Icons.Rounded.Add, new, onNew) }
    else PaneHeader(stringResource(R.string.menu_cron_title), onBack) { RoundIcon(Icons.Rounded.Add, new, filled = true, onClick = onNew) }
    Notice(view.notice, actions.onNoticeShown)
    // What is today and what is next changes while the page is open.
    var now by remember { mutableStateOf(Instant.now()) }
    WhileShown(view.cron.rows) {
        while (true) {
            now = Instant.now()
            delay(30_000)
            // One whose time has come is running or done by now.
            if (jobs.any { job -> !job.paused && instantOf(job.nextRun)?.isBefore(Instant.now()) == true }) actions.onRefresh(Pane.CRON)
        }
    }
    val zone = ZoneId.systemDefault()
    val day = remember(jobs, now, zone) { RoutineDay.of(jobs, now, zone) }
    val date = now.atZone(zone).toLocalDate()
    val news = results.filter { it.unread || it.running }
    // What was read stays at hand for a while, under what is still to come.
    val read = results.filterNot { it.unread || it.running }.take(5)
    val bottom = if (onBack == null) DOCK_ROOM else 28.dp
    val list = rememberLazyListState()
    StayAtTop(list, listOf(news, day.today, day.later, day.resting, read).indexOfFirst { it.isNotEmpty() })
    Pulled(view.cron.loading, { actions.onRefresh(Pane.CRON) }) {
        when {
            view.cron.loading && jobs.isEmpty() && results.isEmpty() -> Column { Loading() }
            view.cron.failed && jobs.isEmpty() -> EmptyState(stringResource(R.string.menu_cron_load_failed), actionLabel = stringResource(R.string.assistant_action_retry_short), onAction = { actions.onRefresh(Pane.CRON) })
            jobs.isEmpty() && results.isEmpty() -> EmptyState(
                stringResource(R.string.menu_cron_empty_title), stringResource(R.string.menu_cron_empty_description), stringResource(R.string.menu_cron_action_new), onNew, seed = only,
            )
            else -> LazyColumn(state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottom), modifier = Modifier.fillMaxSize()) {
                if (view.cron.failed) item(key = "failed", contentType = "note") { RefreshStatusBanner(false, true, stringResource(R.string.menu_cron_refresh_failed)) }
                part("news", R.string.routine_news, news) { ResultRow(it, zone, date, people, only == null) { routines.onResult(it) } }
                part("today", R.string.routine_today, day.today) { JobRow(it, zone, date, people, only == null) { onOpen(it) } }
                part("later", R.string.routine_later, day.later) { JobRow(it, zone, date, people, only == null) { onOpen(it) } }
                part("resting", R.string.routine_resting, day.resting) { job ->
                    JobRow(job, zone, date, people, only == null, trailing = if (job.done) null else ({ RowPill(stringResource(R.string.menu_cron_resume)) { actions.onCronPaused(job, false) } })) { onOpen(job) }
                }
                part("read", R.string.routine_read, read) { ResultRow(it, zone, date, people, only == null) { routines.onResult(it) } }
            }
        }
    }
}

/** A titled card of rows; nothing at all when there are none. */
private fun <T> LazyListScope.part(key: String, title: Int, rows: List<T>, row: @Composable (T) -> Unit) {
    if (rows.isEmpty()) return
    item(key = key, contentType = "part") {
        Column(Modifier.fillMaxWidth()) {
            Text(stringResource(title), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 8.dp))
            Card { rows.forEachIndexed { index, item -> if (index > 0) Line(); row(item) } }
        }
    }
}

/** A white card on the page's ground. */
@Composable
internal fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(BlockShape).background(Ink.Raised).border(1.dp, Ink.Hairline, BlockShape), content = content)

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(Ink.Hairline))

@Composable
private fun JobRow(job: CronJob, zone: ZoneId, today: java.time.LocalDate, people: RoutinePeople, named: Boolean, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val rests = job.paused || job.done
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(start = 18.dp, end = 14.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        val next = if (rests) null else instantOf(job.nextRun)?.atZone(zone)
        if (next != null) Text(RoutineWords.next(next, today), style = InkType.Row.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false, modifier = Modifier.width(78.dp))
        Column(Modifier.weight(1f)) {
            Text(job.name, style = InkType.Row.copy(color = if (rests) Ink.Muted else Ink.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            listOfNotNull(people.title(job.profile).takeIf { named }, if (job.done) stringResource(R.string.routine_done) else RoutineWords.of(job)).joinToString(" · ").takeIf { it.isNotEmpty() }
                ?.let { Text(it, style = InkType.Label.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (job.failed) Text(stringResource(R.string.routine_failed), style = InkType.Label.copy(fontSize = 13.sp, color = Ink.Red), maxLines = 1)
        }
        if (trailing != null) Box(Modifier.padding(start = 10.dp)) { trailing() } else Chevron()
    }
}

@Composable
private fun ResultRow(result: RoutineResult, zone: ZoneId, today: java.time.LocalDate, people: RoutinePeople, named: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (result.unread || result.running) Box(Modifier.padding(end = 7.dp)) { StatusDot(if (result.running) Ink.Green else Ink.Accent, blinking = result.running) }
                Text(result.name, style = InkType.Row.copy(fontWeight = if (result.unread) FontWeight.SemiBold else FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (result.at > 0) Text(RoutineWords.past(Instant.ofEpochSecond(result.at.toLong()).atZone(zone), today), style = InkType.Meta, maxLines = 1, modifier = Modifier.padding(start = 10.dp))
            }
            val said = if (result.running) stringResource(R.string.menu_cron_run_status_running) else result.preview
            listOfNotNull(people.title(result.profile).takeIf { named }, said.ifBlank { null }).joinToString(" · ").takeIf { it.isNotEmpty() }
                ?.let { Text(it, style = InkType.Label.copy(fontSize = 13.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp)) }
        }
    }
}

@Composable
private fun ColumnScope.RoutineDetail(
    job: CronJob, view: MenuView, actions: MenuActions, routines: RoutineActions, people: RoutinePeople, onBack: () -> Unit, onEdit: () -> Unit,
) {
    var deleting by remember { mutableStateOf(false) }
    val runs = view.cronRuns
    val latest by rememberUpdatedState(actions)
    LaunchedEffect(job.id, job.profile, job.lastRun) {
        latest.onCronRuns(job)
        // What came of a run is filed a moment after its end.
        if (job.lastRun != null) {
            delay(2_500)
            latest.onCronRuns(job)
        }
    }
    DisposableEffect(job.id, job.profile) { onDispose { latest.onCronRunsClose() } }
    // A run that is on its way is looked at again until it ends.
    val going = runs.rows.any { it.active }
    WhileShown(going, job.id) {
        while (going) {
            delay(6_000)
            latest.onCronRuns(job)
            latest.onRefresh(Pane.CRON)
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.menu_back_cd), filled = true, onClick = onBack)
        Box(Modifier.weight(1f))
        Box {
            var more by remember { mutableStateOf(false) }
            RoundIcon(Icons.Rounded.MoreHoriz, stringResource(R.string.chat_action_more), filled = true) { more = true }
            InkMenu(more, onDismiss = { more = false }) {
                InkMenuRow(Icons.Rounded.Edit, stringResource(R.string.routine_edit)) { more = false; onEdit() }
                InkMenuRow(Icons.Rounded.DeleteOutline, stringResource(R.string.menu_cron_delete), danger = true) { more = false; deleting = true }
            }
        }
    }
    Notice(view.notice, actions.onNoticeShown)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp)) {
        val bot = people.of(job.profile)
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            BotAvatar((job.profile ?: bot?.name)?.let(people.avatar), 56.dp, seed = job.profile?.takeUnless { bot?.own == true })
            Column(Modifier.padding(start = 14.dp)) {
                Text(job.name, style = InkType.Display.copy(fontSize = 22.sp, lineHeight = 29.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
                listOfNotNull(people.title(job.profile), RoutineWords.of(job)).joinToString(" · ").takeIf { it.isNotEmpty() }?.let { Text(it, style = InkType.Label) }
            }
        }
        job.task?.let { task ->
            Card(Modifier.padding(top = 18.dp)) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                    Text(stringResource(R.string.routine_task), style = InkType.Meta)
                    Text(task, style = InkType.Body, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        if (!job.done) Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.menu_cron_run_now), filled = true, modifier = Modifier.weight(1f), enabled = !going) { actions.onCronRun(job) }
            PillButton(stringResource(if (job.paused) R.string.menu_cron_resume else R.string.menu_cron_pause), filled = false, modifier = Modifier.weight(1f)) { actions.onCronPaused(job, !job.paused) }
        }
        if (!job.done) Card(Modifier.padding(top = 14.dp)) {
            ToggleRow(stringResource(R.string.routine_ring), stringResource(R.string.routine_ring_detail), RoutineAlerts.rings(job), Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) { routines.onRing(job, it) }
        }
        if (job.failed) Card(Modifier.padding(top = 14.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
                Text(stringResource(R.string.routine_failed), style = InkType.Row.copy(color = Ink.Red))
                job.lastError?.let { Text(it, style = InkType.Label, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)) }
                PillButton(stringResource(R.string.routine_repair), filled = false, modifier = Modifier.padding(top = 12.dp)) { routines.onRepair(job) }
            }
        }
        Text(stringResource(R.string.routine_runs), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 20.dp, bottom = 8.dp))
        when {
            runs.rows.isEmpty() && runs.loading -> LoadingIndicator(Modifier.padding(start = 6.dp))
            runs.rows.isEmpty() -> Text(stringResource(if (runs.failed) R.string.menu_cron_history_load_failed else R.string.menu_cron_history_empty), style = InkType.Label, modifier = Modifier.padding(start = 6.dp))
            else -> Card { runs.rows.forEachIndexed { index, run -> if (index > 0) Line(); RunRow(run) { routines.onRun(job, run) } } }
        }
    }
    if (deleting) ConfirmDialog(
        stringResource(R.string.menu_cron_delete_title), stringResource(R.string.menu_cron_delete_body, job.name), stringResource(R.string.menu_cron_delete_confirm), onDismiss = { deleting = false }, danger = true,
    ) {
        deleting = false
        actions.onCronDelete(job)
    }
}

@Composable
private fun RunRow(run: CronRun, onOpen: () -> Unit) {
    val status = cronRunStatusRes(run)
    val color = when (status) {
        R.string.menu_cron_run_status_failed -> Ink.Red
        R.string.menu_cron_run_status_running, R.string.menu_cron_run_status_completed -> Ink.Green
        else -> Ink.Faint
    }
    Row(
        Modifier.fillMaxWidth().then(if (run.chat) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier).heightIn(min = 52.dp).padding(start = 18.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(color, blinking = run.active)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            val zone = ZoneId.systemDefault()
            val at = run.startedAt?.takeIf { it > 0 }?.let { RoutineWords.past(Instant.ofEpochSecond(it.toLong()).atZone(zone), java.time.LocalDate.now(zone)) }
            Text(at ?: stringResource(status), style = InkType.Row, maxLines = 1)
            run.preview?.let { Text(it, style = InkType.Label.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Text(stringResource(status), style = InkType.Label)
        if (run.chat) Chevron() else Box(Modifier.width(22.dp))
    }
}

private val RHYTHMS = listOf(Rhythm.DAILY to R.string.routine_daily, Rhythm.WEEKDAYS to R.string.routine_weekdays, Rhythm.WEEKLY to R.string.routine_weekly, Rhythm.OTHER to R.string.routine_other)

@Composable
private fun ColumnScope.RoutineForm(job: CronJob?, people: RoutinePeople, only: String?, routines: RoutineActions, onLeave: () -> Unit) {
    val before = remember { RoutineTime.of(job?.let { it.scheduleExpr ?: it.schedule } ?: RoutineTime(Rhythm.DAILY).expression()) }
    val first = remember { RoutineDraft(job?.task.orEmpty(), before, job?.profile ?: only ?: people.of(null)?.name ?: people.bots.firstOrNull()?.name, job?.let(RoutineAlerts::rings) ?: true) }
    var task by rememberSaveable { mutableStateOf(first.task) }
    var rhythm by rememberSaveable { mutableStateOf(before.rhythm) }
    var hour by rememberSaveable { mutableIntStateOf(before.hour) }
    var minute by rememberSaveable { mutableIntStateOf(before.minute) }
    var days by rememberSaveable { mutableStateOf(before.days.sorted()) }
    var other by rememberSaveable { mutableStateOf(before.other) }
    var profile by rememberSaveable { mutableStateOf(first.profile) }
    var rings by rememberSaveable { mutableStateOf(first.rings) }
    var saving by remember { mutableStateOf(false) }
    var wrong by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var clock by remember { mutableStateOf(false) }
    // What the picked rhythm does not use is left out, so going there and back counts as no change.
    val time = when (rhythm) {
        Rhythm.OTHER -> RoutineTime(rhythm, other = other)
        Rhythm.WEEKLY -> RoutineTime(rhythm, hour, minute, days.toSet())
        else -> RoutineTime(rhythm, hour, minute)
    }
    val draft = RoutineDraft(task, time, profile, rings)
    val leave = { if (saving) Unit else if (draft == first) onLeave() else leaving = true }
    BackHandler(onBack = leave)
    val focus = LocalFocusManager.current
    PaneHeader(stringResource(if (job == null) R.string.menu_cron_action_new else R.string.routine_edit), onBack = leave)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
        Heading(R.string.routine_task)
        val hint = stringResource(R.string.routine_task_hint)
        BasicTextField(
            task, { task = it.take(4_000); wrong = null }, textStyle = InkType.Body, cursorBrush = SolidColor(Ink.Accent), minLines = 4, maxLines = 12,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        ) { words ->
            Box(Modifier.fillMaxWidth().clip(BlockShape).background(Ink.Raised).border(1.dp, Ink.Hairline, BlockShape).padding(horizontal = 18.dp, vertical = 14.dp)) {
                if (task.isEmpty()) Text(hint, style = InkType.Body.copy(color = Ink.Muted))
                words()
            }
        }
        Heading(R.string.routine_when)
        Choices { RHYTHMS.forEach { (kind, label) -> Pick(stringResource(label), rhythm == kind) { rhythm = kind; wrong = null } } }
        if (rhythm == Rhythm.WEEKLY) Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..7).forEach { day ->
                val on = day in days
                Box(
                    Modifier.weight(1f).height(46.dp).clip(CircleShape).background(if (on) Ink.Primary else Ink.Raised).border(1.dp, if (on) Color.Transparent else Ink.Hairline, CircleShape)
                        .toggleable(on, role = Role.Checkbox) { days = if (on) days - day else (days + day).sorted(); wrong = null },
                    contentAlignment = Alignment.Center,
                ) { Text(RoutineWords.days(setOf(day)), style = InkType.Label.copy(fontWeight = FontWeight.Medium, color = if (on) Ink.OnPrimary else Ink.Text)) }
            }
        }
        if (rhythm == Rhythm.OTHER) InkField(other, { other = it.take(120); wrong = null }, null, Modifier.padding(top = 10.dp), hint = stringResource(R.string.routine_other_hint), note = stringResource(R.string.routine_other_note), onFill = true)
        else Card(Modifier.padding(top = 10.dp)) {
            val label = stringResource(R.string.routine_time)
            val shown = RoutineWords.clock(hour, minute)
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { focus.clearFocus(); clock = true }.semantics(mergeDescendants = true) { }.heightIn(min = 60.dp).padding(start = 18.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = InkType.Row, modifier = Modifier.weight(1f))
                Text(shown, style = InkType.Row.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Ink.Fill).padding(horizontal = 14.dp, vertical = 9.dp))
            }
        }
        // Whose routine it is cannot be changed later: each bot keeps its own.
        if (job == null && only == null && people.bots.size > 1) {
            Heading(R.string.routine_who)
            Choices { people.bots.forEach { bot -> Pick(bot.title, profile == bot.name) { profile = bot.name } } }
        }
        Card(Modifier.padding(top = 20.dp)) {
            ToggleRow(stringResource(R.string.routine_ring), stringResource(R.string.routine_ring_detail), rings, Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) { rings = it }
        }
        wrong?.let { Text(it, style = InkType.Label.copy(color = Ink.Red), modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
    }
    PillButton(
        stringResource(if (saving) R.string.bot_saving else if (job == null) R.string.routine_make else R.string.menu_cron_edit_schedule_save), filled = true,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp).heightIn(min = 54.dp), enabled = draft.ready && !saving,
    ) {
        saving = true
        wrong = null
        focus.clearFocus()
        routines.onSave(draft, job) { why ->
            saving = false
            if (why == null) onLeave() else wrong = why
        }
    }
    if (clock) ClockDialog(hour, minute, onDismiss = { clock = false }) { h, m -> hour = h; minute = m; clock = false }
    if (leaving) ConfirmDialog(
        stringResource(R.string.bot_unsaved_title), stringResource(if (job == null) R.string.routine_unsaved_body else R.string.bot_unsaved_body), stringResource(R.string.bot_unsaved_leave), onDismiss = { leaving = false }, danger = true,
    ) { leaving = false; onLeave() }
}

@Composable
internal fun Heading(label: Int) = Text(stringResource(label), style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp))

@Composable
internal fun Choices(content: @Composable () -> Unit) = FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** A choice on the page's own ground: white until it is picked. */
@Composable
internal fun Pick(label: String, selected: Boolean, many: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape).background(if (selected) Ink.Primary else Ink.Raised).border(1.dp, if (selected) Color.Transparent else Ink.Hairline, CircleShape)
            .then(if (many) Modifier.toggleable(selected, role = Role.Checkbox) { onClick() } else Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick)).heightIn(min = 46.dp).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = InkType.Label.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (selected) Ink.OnPrimary else Ink.Text), maxLines = 1) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClockDialog(hour: Int, minute: Int, onDismiss: () -> Unit, onPick: (Int, Int) -> Unit) {
    val state = rememberTimePickerState(hour, minute, is24Hour = false)
    InkDialog(onDismiss) {
        Text(stringResource(R.string.routine_time), style = InkType.Title)
        TimePicker(
            state, Modifier.align(Alignment.CenterHorizontally),
            colors = TimePickerDefaults.colors(
                clockDialColor = if (Ink.dark) Ink.Raised else Ink.Fill, selectorColor = Ink.Primary, clockDialSelectedContentColor = Ink.OnPrimary, clockDialUnselectedContentColor = Ink.Text,
                timeSelectorSelectedContainerColor = Ink.Primary, timeSelectorSelectedContentColor = Ink.OnPrimary,
                timeSelectorUnselectedContainerColor = Ink.FillStrong, timeSelectorUnselectedContentColor = Ink.Text,
                periodSelectorSelectedContainerColor = Ink.Primary, periodSelectorSelectedContentColor = Ink.OnPrimary, periodSelectorUnselectedContentColor = Ink.Text, periodSelectorBorderColor = Ink.Hairline,
            ),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.chat_action_cancel), filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
            PillButton(stringResource(R.string.routine_time_pick), filled = true, modifier = Modifier.weight(1f)) { onPick(state.hour, state.minute) }
        }
    }
}
