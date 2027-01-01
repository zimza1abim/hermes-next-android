package com.hermeswebui.android.assistant

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShortText
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R

/** What the pages of one bot show: its settings, and the bots there are to change to. */
internal class BotPageModel(
    val view: BotView,
    val bots: List<ProfileRow> = emptyList(),
    val avatar: (String) -> ImageBitmap? = { null },
    val limits: BotLimits? = null,
) {
    val bot: ProfileRow? get() = bots.firstOrNull { it.name == view.profile }
    val title: String get() = bot?.title ?: view.profile
}

/** The board and the things the bots made: pages of their own in the menu, and of each bot. */
internal class WorkPages(
    val kanban: KanbanView = KanbanView(),
    val kanbanActions: KanbanActions = KanbanActions(),
    val artifacts: ArtifactsView = ArtifactsView(),
    val artifactActions: ArtifactActions = ArtifactActions(),
)

internal class BotActions(
    /** Shows this bot's page; null is the server's own bot. */
    val onOpen: (String?) -> Unit = {},
    /** Back from the bot's page to where it was opened. */
    val onLeave: () -> Unit = {},
    val onRefresh: (Pane) -> Unit = {},
    val onNoticeShown: () -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onPickPicture: () -> Unit = {},
    val onClearPicture: () -> Unit = {},
    val onModel: (AssistantModel, Boolean) -> Unit = { _, _ -> },
    val onDropQuestion: () -> Unit = {},
    val onEffort: (String) -> Unit = {},
    val onSpares: (List<SpareModel>) -> Unit = {},
    val onSwitch: (BotPart, BotSwitch, Boolean) -> Unit = { _, _, _ -> },
    val onAddMcp: (name: String, address: String, token: String, added: () -> Unit) -> Unit = { _, _, _, _ -> },
    val onRemoveMcp: (BotSwitch) -> Unit = {},
    val onTryMcp: (BotSwitch) -> Unit = {},
    val onSoul: (String) -> Unit = {},
    val onDescription: (String) -> Unit = {},
    val onReadMemory: (BotMemory, (String?) -> Unit) -> Unit = { _, _ -> },
    val onSaveMemory: (BotMemory, String) -> Unit = { _, _ -> },
    val onForget: (BotMemory) -> Unit = {},
    val onUsageDays: (Int) -> Unit = {},
)

/** A bot's page and the pages under it. Every change is written as it is made; only longer texts have a button to save. */
@Composable
internal fun ColumnScope.BotPanes(pane: Pane, model: BotPageModel, menu: MenuView, menuActions: MenuActions, actions: BotActions, work: WorkPages) {
    val view = model.view
    val up = { menuActions.onPane(pane.parent) }
    val refresh: @Composable () -> Unit = { RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd)) { actions.onRefresh(pane) } }
    view.question?.let { question ->
        ConfirmDialog(
            title = stringResource(R.string.bot_model_question_title, modelName(question.model.model)),
            body = question.message.ifBlank { stringResource(R.string.bot_model_question_body) },
            confirm = stringResource(R.string.bot_model_question_yes),
            onDismiss = actions.onDropQuestion,
        ) { actions.onModel(question.model, true) }
    }
    when (pane) {
        Pane.BOT -> BotHome(model, menu, menuActions, actions)
        Pane.BOT_MODEL -> {
            PaneHeader(stringResource(R.string.bot_model), onBack = up, trailing = refresh)
            Notice(view.notice, actions.onNoticeShown)
            BotModels(view, model.limits, actions)
        }
        Pane.BOT_PROVIDERS -> {
            PaneHeader(stringResource(R.string.bot_providers), onBack = up, trailing = refresh)
            Pages(view.models.providers, view.models.loading, view.models.failed, stringResource(R.string.bot_providers_empty), { actions.onRefresh(Pane.BOT_PROVIDERS) }) { providers ->
                item { InkGroup { providers.forEach { InkFact(it.name, stringResource(R.string.bot_providers_models, it.models.size)) } } }
                item { WebNote(stringResource(R.string.bot_providers_note), menuActions.onWebapp) }
            }
        }
        Pane.BOT_SKILLS -> SwitchPage(BotPart.SKILL, stringResource(R.string.bot_skills), stringResource(R.string.bot_skills_note), view, up, refresh, actions)
        Pane.BOT_TOOLS -> SwitchPage(BotPart.TOOL, stringResource(R.string.bot_advanced), stringResource(R.string.bot_tools_note), view, up, refresh, actions) {
            var editing by remember { mutableStateOf(false) }
            val about = view.detail?.description
            InkGroup(Modifier.padding(bottom = 6.dp)) {
                InkRow(Icons.Rounded.ShortText, stringResource(R.string.bot_description), about?.ifBlank { null } ?: stringResource(R.string.bot_description_hint), onClick = { if (about != null) editing = true }) { Chevron() }
            }
            SectionTitle(stringResource(R.string.menu_section_toolsets), null, Modifier.padding(horizontal = 6.dp))
            if (editing) TextDialog(stringResource(R.string.bot_description), about.orEmpty(), lines = 4, onDismiss = { editing = false }) {
                editing = false
                actions.onDescription(it)
            }
        }
        Pane.BOT_PLUGINS -> SwitchPage(BotPart.PLUGIN, stringResource(R.string.menu_section_plugins), stringResource(R.string.bot_plugins_note), view, up, refresh, actions)
        Pane.BOT_CHANNELS -> SwitchPage(BotPart.CHANNEL, stringResource(R.string.bot_channels), stringResource(R.string.bot_channels_note), view, up, refresh, actions, onWeb = menuActions.onWebapp)
        Pane.BOT_MCP -> {
            var adding by remember { mutableStateOf(false) }
            var opened by remember { mutableStateOf<String?>(null) }
            SwitchPage(
                BotPart.MCP, stringResource(R.string.bot_mcp), stringResource(R.string.bot_mcp_note), view, up,
                trailing = { RoundIcon(Icons.Rounded.Add, stringResource(R.string.bot_mcp_add), filled = true) { adding = true } }, actions, onRow = { opened = it.key },
            )
            if (adding) McpDialog(BotView.NEW_MCP in view.saving, onDismiss = { adding = false }) { name, address, token -> actions.onAddMcp(name, address, token) { adding = false } }
            view.part(BotPart.MCP).rows.firstOrNull { it.key == opened }?.let { row -> McpSheet(row, view.tries[row.key], actions, menuActions.onWebapp) { opened = null } }
        }
        Pane.BOT_PROJECTS -> {
            PaneHeader(stringResource(R.string.bot_projects), onBack = up, trailing = refresh)
            Pages(view.projects.rows, view.projects.loading, view.projects.failed, stringResource(R.string.bot_projects_empty), { actions.onRefresh(Pane.BOT_PROJECTS) }) { projects ->
                item { InkGroup { projects.forEach { InkFact(it.name, null, it.place) } } }
                item { WebNote(stringResource(R.string.bot_projects_note), menuActions.onWebapp) }
            }
        }
        Pane.BOT_KANBAN -> KanbanPage(work.kanban, KanbanPeople(model.bots, model.avatar), view.profile, up, work.kanbanActions)
        Pane.BOT_ARTIFACTS -> ArtifactsPage(work.artifacts, view.profile, up, work.artifactActions)
        Pane.BOT_SOUL -> SoulPage(view, up, actions)
        Pane.BOT_MEMORY -> {
            PaneHeader(stringResource(R.string.bot_memory), onBack = up, trailing = refresh)
            Notice(view.notice, actions.onNoticeShown)
            MemoryPage(view, actions)
        }
        Pane.BOT_USAGE -> {
            PaneHeader(stringResource(R.string.bot_usage), onBack = up, trailing = refresh)
            UsagePage(view, actions)
        }
        else -> Unit
    }
}

@Composable
private fun ColumnScope.BotHome(model: BotPageModel, menu: MenuView, menuActions: MenuActions, actions: BotActions) {
    val view = model.view
    val picture = model.avatar(view.profile)
    var renaming by remember(view.profile) { mutableStateOf(false) }
    var picturing by remember(view.profile) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.menu_back_cd), filled = true, onClick = actions.onLeave)
        // The other bots stand beside the open one, a tap away.
        Row(Modifier.weight(1f).padding(horizontal = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally)) {
            if (model.bots.size > 1) model.bots.forEach { bot ->
                val here = bot.name == view.profile
                Box(
                    Modifier.size(48.dp).clip(CircleShape).selectable(here, role = Role.Tab) { if (!here) actions.onOpen(bot.name) }
                        .semantics { contentDescription = bot.title }.alpha(if (here) 1f else 0.42f),
                    contentAlignment = Alignment.Center,
                ) { BotAvatar(model.avatar(bot.name), 38.dp, seed = bot.name.takeUnless { bot.own }) }
            }
        }
        RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd), filled = true) { actions.onRefresh(Pane.BOT) }
    }
    Notice(view.notice, actions.onNoticeShown)
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
        item(key = "face") {
            Column(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val label = stringResource(R.string.bot_picture_change)
                Box(Modifier.clip(RoundedCornerShape(40.dp)).clickable(onClickLabel = label, role = Role.Button) { picturing = true }.padding(6.dp)) {
                    BotAvatar(picture, 112.dp, seed = view.profile.takeUnless { model.bot?.own == true }, working = BotView.PICTURE in view.saving)
                    Box(Modifier.align(Alignment.BottomEnd).size(36.dp).floating(CircleShape, 4.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PhotoCamera, label, tint = Ink.Text, modifier = Modifier.size(19.dp))
                    }
                }
                Text(model.title, style = InkType.Display.copy(fontSize = 24.sp, lineHeight = 32.sp), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                view.detail?.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = InkType.Label, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, start = 16.dp, end = 16.dp))
                }
                if (view.failed && view.detail == null) {
                    Text(stringResource(R.string.bot_load_failed), style = InkType.Label.copy(color = Ink.Red), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    PillButton(stringResource(R.string.assistant_action_retry_short), filled = false, modifier = Modifier.padding(top = 8.dp)) { actions.onRefresh(Pane.BOT) }
                }
            }
        }
        fun count(part: BotPart) = view.part(part).rows.takeIf { it.isNotEmpty() }?.count { it.on }?.toString()
        item(key = "bot") {
            InkGroup {
                val chosen = view.detail?.model
                ValueRow(Icons.AutoMirrored.Rounded.Label, stringResource(R.string.bot_name), model.title.takeUnless { BotView.NAME in view.saving } ?: "…", leads = false) { renaming = true }
                ValueRow(Icons.Rounded.Memory, stringResource(R.string.bot_model), if (BotView.MODEL in view.saving) "…" else chosen?.let { modelName(it.model) }, chosen?.provider?.ifBlank { null }) { menuActions.onPane(Pane.BOT_MODEL) }
                ValueRow(Icons.Rounded.Key, stringResource(R.string.bot_providers)) { menuActions.onPane(Pane.BOT_PROVIDERS) }
                ValueRow(Icons.Rounded.School, stringResource(R.string.bot_skills), count(BotPart.SKILL) ?: view.detail?.skills?.toString()) { menuActions.onPane(Pane.BOT_SKILLS) }
            }
        }
        item(key = "links-title") { SectionTitle(stringResource(R.string.bot_section_links), null, Modifier.padding(start = 6.dp, top = 14.dp)) }
        item(key = "links") {
            InkGroup {
                ValueRow(Icons.Rounded.Hub, stringResource(R.string.bot_channels), count(BotPart.CHANNEL)) { menuActions.onPane(Pane.BOT_CHANNELS) }
                ValueRow(Icons.Rounded.Extension, stringResource(R.string.menu_section_plugins), count(BotPart.PLUGIN)) { menuActions.onPane(Pane.BOT_PLUGINS) }
                ValueRow(Icons.Rounded.Cable, stringResource(R.string.bot_mcp), count(BotPart.MCP) ?: view.detail?.servers?.toString()) { menuActions.onPane(Pane.BOT_MCP) }
            }
        }
        item(key = "work-title") { SectionTitle(stringResource(R.string.bot_section_work), null, Modifier.padding(start = 6.dp, top = 14.dp)) }
        item(key = "work") {
            val jobs = menu.cron.rows.count { it.profile == view.profile || (it.profile == null && model.bot?.own == true) }
            InkGroup {
                ValueRow(Icons.Rounded.Folder, stringResource(R.string.bot_projects)) { menuActions.onPane(Pane.BOT_PROJECTS) }
                ValueRow(Icons.Rounded.Schedule, stringResource(R.string.menu_cron_title), jobs.takeIf { it > 0 }?.toString()) { menuActions.onPane(Pane.BOT_CRON) }
                ValueRow(Icons.Rounded.PhotoLibrary, stringResource(R.string.artifacts_title)) { menuActions.onPane(Pane.BOT_ARTIFACTS) }
                ValueRow(Icons.Rounded.ViewKanban, stringResource(R.string.kanban_title)) { menuActions.onPane(Pane.BOT_KANBAN) }
            }
        }
        item(key = "agent-title") { SectionTitle(stringResource(R.string.bot_section_agent), null, Modifier.padding(start = 6.dp, top = 14.dp)) }
        item(key = "agent") {
            InkGroup {
                ValueRow(Icons.Rounded.AutoAwesome, stringResource(R.string.bot_soul)) { menuActions.onPane(Pane.BOT_SOUL) }
                ValueRow(Icons.Rounded.Psychology, stringResource(R.string.bot_memory)) { menuActions.onPane(Pane.BOT_MEMORY) }
                ValueRow(Icons.Rounded.BarChart, stringResource(R.string.bot_usage)) { menuActions.onPane(Pane.BOT_USAGE) }
            }
        }
        item(key = "advanced") {
            InkGroup(Modifier.padding(top = 18.dp)) {
                ValueRow(Icons.Rounded.Handyman, stringResource(R.string.bot_advanced)) { menuActions.onPane(Pane.BOT_TOOLS) }
            }
        }
    }
    if (renaming) TextDialog(stringResource(R.string.bot_name), model.title, max = 60, blank = false, onDismiss = { renaming = false }) {
        renaming = false
        actions.onRename(it)
    }
    if (picturing) InkSheet({ picturing = false }) {
        InkGroup {
            InkRow(Icons.Rounded.Image, stringResource(R.string.bot_picture_pick), onClick = { picturing = false; actions.onPickPicture() })
            if (picture != null) InkRow(Icons.Rounded.Face, stringResource(R.string.bot_picture_clear), stringResource(R.string.bot_picture_clear_detail), onClick = { picturing = false; actions.onClearPicture() })
        }
        Text(stringResource(R.string.bot_picture_note), style = InkType.Meta, modifier = Modifier.padding(start = 6.dp, top = 12.dp))
    }
}

/** A row that says how something is set, at its far end, and leads to where it is changed. */
@Composable
internal fun ValueRow(icon: ImageVector, title: String, value: String? = null, under: String? = null, leads: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 58.dp).padding(start = 18.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Ink.Text, modifier = Modifier.size(22.dp))
        Text(title, style = InkType.Row, maxLines = 1, modifier = Modifier.padding(start = 16.dp, end = 16.dp))
        Column(Modifier.weight(1f).padding(end = 6.dp), horizontalAlignment = Alignment.End) {
            if (value != null) Text(value, style = InkType.Label.copy(fontSize = 15.sp, lineHeight = 20.sp, color = Ink.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (under != null) Text(under, style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (leads) Chevron()
    }
}

/** A line of a group that only tells. */
@Composable
internal fun InkFact(title: String, value: String?, under: String? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = InkType.Row, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (under != null) Text(under, style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (value != null) Text(value, style = InkType.Label.copy(fontSize = 15.sp), maxLines = 1, modifier = Modifier.padding(start = 12.dp))
    }
}

/** What this app leaves to the web version, and the way there. */
@Composable
private fun WebNote(text: String, onWeb: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 16.dp)) {
        Text(text, style = InkType.Label)
        PillButton(stringResource(R.string.bot_open_web), filled = false, modifier = Modifier.padding(top = 12.dp), icon = Icons.AutoMirrored.Rounded.OpenInNew, onClick = onWeb)
    }
}

/** A list page in its three states: being read, not readable, and there. */
@Composable
private fun <T> ColumnScope.Pages(rows: List<T>, loading: Boolean, failed: Boolean, empty: String, onRetry: () -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.(List<T>) -> Unit) {
    when {
        rows.isEmpty() && loading -> Loading()
        rows.isEmpty() && failed -> EmptyState(stringResource(R.string.menu_load_failed), actionLabel = stringResource(R.string.assistant_action_retry_short), onAction = onRetry)
        rows.isEmpty() -> EmptyState(empty)
        else -> {
            RefreshStatusBanner(loading = loading, failed = failed, failureText = stringResource(R.string.menu_refresh_failed))
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp), modifier = Modifier.fillMaxSize()) { content(rows) }
        }
    }
}

/** The page that shows them. */
private val BotPart.page: Pane
    get() = when (this) {
        BotPart.SKILL -> Pane.BOT_SKILLS
        BotPart.TOOL -> Pane.BOT_TOOLS
        BotPart.PLUGIN -> Pane.BOT_PLUGINS
        BotPart.CHANNEL -> Pane.BOT_CHANNELS
        BotPart.MCP -> Pane.BOT_MCP
    }

/** Everything of one kind the bot has, each with its switch. */
@Composable
private fun ColumnScope.SwitchPage(
    part: BotPart, title: String, note: String, view: BotView, onBack: () -> Unit, trailing: @Composable () -> Unit, actions: BotActions,
    onRow: ((BotSwitch) -> Unit)? = null, onWeb: (() -> Unit)? = null, head: (@Composable () -> Unit)? = null,
) {
    PaneHeader(title, onBack = onBack, trailing = trailing)
    Notice(view.notice, actions.onNoticeShown)
    val listing = view.part(part)
    var query by rememberSaveable(view.profile, part) { mutableStateOf("") }
    val needle = query.trim()
    val shown = remember(listing.rows, needle) {
        if (needle.isEmpty()) listing.rows else listing.rows.filter { it.title.contains(needle, true) || it.detail.orEmpty().contains(needle, true) || it.note.orEmpty().contains(needle, true) }
    }
    if (listing.rows.size > SEARCH_FROM) SearchField(query, { query = it }, stringResource(R.string.menu_capabilities_search_hint), Modifier.padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 4.dp))
    when {
        head == null && listing.rows.isEmpty() && listing.loading -> Loading()
        head == null && listing.rows.isEmpty() && listing.failed -> EmptyState(stringResource(R.string.menu_load_failed), actionLabel = stringResource(R.string.assistant_action_retry_short), onAction = { actions.onRefresh(part.page) })
        head == null && listing.rows.isEmpty() -> EmptyState(stringResource(R.string.menu_empty_none))
        else -> {
            RefreshStatusBanner(loading = listing.loading, failed = listing.failed, failureText = stringResource(R.string.menu_refresh_failed))
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
                if (head != null) item(key = "head") { Column { head() } }
                if (listing.rows.isNotEmpty()) item(key = "count") {
                    Text(stringResource(R.string.menu_capabilities_enabled_count, listing.rows.count { it.on }, listing.rows.size), style = InkType.Meta, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
                }
                items(shown, key = { "row-${it.key}" }, contentType = { "switch" }) { row -> SwitchRow(row, view.saving(part, row.key), onRow) { on -> actions.onSwitch(part, row, on) } }
                if (shown.isEmpty() && needle.isNotEmpty()) item(key = "none") { Text(stringResource(R.string.menu_search_no_match), style = InkType.Label, modifier = Modifier.padding(6.dp)) }
                item(key = "note") {
                    if (onWeb != null) WebNote(note, onWeb) else Text(note, style = InkType.Label, modifier = Modifier.padding(horizontal = 6.dp, vertical = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(row: BotSwitch, saving: Boolean, onRow: ((BotSwitch) -> Unit)?, onSwitch: (Boolean) -> Unit) {
    val able = row.fixed == null
    val flip = Modifier.toggleable(row.on, enabled = able && !saving, role = Role.Switch, onValueChange = onSwitch)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).then(if (onRow != null) Modifier.clickable(role = Role.Button) { onRow(row) } else flip)
            .heightIn(min = 60.dp).padding(horizontal = 6.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.title, style = InkType.Row.copy(color = if (row.on) Ink.Text else Ink.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                row.note?.let { Text(it, style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp)) }
            }
            (row.fixed ?: row.detail)?.let { Text(it, style = InkType.Label.copy(fontSize = 13.sp, lineHeight = 18.sp), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (able) {
            val name = row.title
            Box(
                Modifier.alpha(if (saving) 0.5f else 1f).then(if (onRow != null) Modifier.clip(CircleShape).then(flip).semantics { contentDescription = name }.heightIn(min = 48.dp).padding(horizontal = 4.dp) else Modifier),
                contentAlignment = Alignment.Center,
            ) { InkToggle(row.on) }
        }
    }
}

@Composable
private fun ColumnScope.BotModels(view: BotView, limits: BotLimits?, actions: BotActions) {
    var adding by remember { mutableStateOf(false) }
    var query by rememberSaveable(view.profile) { mutableStateOf("") }
    val needle = query.trim()
    val chosen = view.detail?.model
    val shown = remember(view.models.providers, needle) {
        view.models.providers.mapNotNull { provider ->
            val all = needle.isEmpty() || provider.name.contains(needle, true)
            provider.models.filter { all || it.model.contains(needle, true) || modelName(it.model).contains(needle, true) }.takeIf { it.isNotEmpty() }?.let { provider to it }
        }
    }
    LazyColumn(contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
        item(key = "effort-title") { SectionTitle(stringResource(R.string.assistant_menu_thinking), null, Modifier.padding(horizontal = 12.dp)) }
        item(key = "effort") { EffortChips(view.effort, { it?.let(actions.onEffort) }, standard = false) }
        if (needle.isEmpty()) {
            if (limits != null && limits.limits.isNotEmpty()) item(key = "limits") { LimitList(limits) }
            view.spares?.let { spares -> item(key = "spares") { SpareList(spares, view.models.providers, BotView.SPARES in view.saving, { adding = true }, actions.onSpares) } }
            item(key = "models-title") { SectionTitle(stringResource(R.string.bot_model_own), null, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp)) }
        }
        item(key = "search") {
            SearchField(query, { query = it }, stringResource(R.string.assistant_model_search_hint), Modifier.padding(horizontal = 6.dp).padding(top = 10.dp, bottom = 4.dp))
        }
        // The model in use may be one the list does not have.
        if (chosen != null && needle.isEmpty() && view.models.providers.none { chosen in it.models }) item(key = "chosen") {
            ModelRow(modelName(chosen.model), chosen.provider.ifBlank { chosen.model }, true) {}
        }
        shown.forEachIndexed { place, (provider, models) ->
            item(key = "provider-$place") { SectionTitle(provider.name, null, Modifier.padding(horizontal = 12.dp)) }
            items(models, key = { "$place ${it.key}" }) { entry -> ModelRow(modelName(entry.model), entry.model, entry == chosen) { if (entry != chosen) actions.onModel(entry, false) } }
        }
        if (shown.isEmpty()) item(key = "state") {
            when {
                view.models.loading -> Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                else -> Text(
                    stringResource(if (view.models.failed) R.string.assistant_model_load_failed else if (needle.isEmpty()) R.string.assistant_model_no_providers else R.string.assistant_model_no_match),
                    style = InkType.Label, modifier = Modifier.padding(12.dp),
                )
            }
        }
        item(key = "note") { Text(stringResource(R.string.bot_model_note), style = InkType.Label, modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp)) }
    }
    if (adding) InkSheet(onDismiss = { adding = false }) {
        Text(stringResource(R.string.spares_add), style = InkType.Title, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        val there = view.spares.orEmpty()
        val free = view.models.providers.map { provider -> provider.name to provider.models.filter { entry -> entry != chosen && there.none { it.provider == entry.provider && it.model == entry.model } } }.filter { it.second.isNotEmpty() }
        if (free.isEmpty()) Text(stringResource(R.string.spares_none), style = InkType.Label, modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
            free.forEachIndexed { place, (provider, free) ->
                item(key = "spare-provider-$place") { SectionTitle(provider, null, Modifier.padding(horizontal = 6.dp)) }
                items(free, key = { "spare $place ${it.key}" }) { entry -> ModelRow(modelName(entry.model), entry.model, false) { adding = false; actions.onSpares(there + SpareModel.of(entry)) } }
            }
        }
    }
}

/** How much is left at each provider the bot can use. */
@Composable
private fun LimitList(limits: BotLimits) {
    Column(Modifier.padding(horizontal = 6.dp)) {
        SectionTitle(stringResource(R.string.limits_title), null, Modifier.padding(horizontal = 6.dp))
        InkGroup {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Those that say something first.
                limits.limits.sortedBy { it.windows.isEmpty() }.forEach { limit ->
                    val tight = limit.tightest
                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(limit.name, style = InkType.Row, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(
                                if (tight == null) stringResource(R.string.limits_unknown) else listOfNotNull(listOfNotNull(tight.span, stringResource(R.string.limits_left, tight.left)).joinToString(" "), LimitProtocol.until(tight.resetsAt, java.time.Instant.now())?.let { stringResource(R.string.limits_full, it) }).joinToString(" · "),
                                style = InkType.Label.copy(fontSize = 13.sp), maxLines = 1, modifier = Modifier.padding(start = 10.dp),
                            )
                        }
                        if (tight != null) Box(Modifier.padding(top = 7.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(Ink.FillStrong)) {
                            Box(Modifier.fillMaxWidth((tight.left / 100f).coerceIn(0f, 1f)).height(6.dp).clip(CircleShape).background(if (tight.left <= 10) Ink.Red else if (tight.left <= 25) Ink.Amber else Ink.Green))
                        }
                    }
                }
            }
        }
    }
}

/** The models that take over, in their turn: a tap offers to move or to take one out. */
@Composable
private fun SpareList(spares: List<SpareModel>, providers: List<CatalogProvider>, saving: Boolean, onAdd: () -> Unit, onChange: (List<SpareModel>) -> Unit) {
    Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp)) {
        SectionTitle(stringResource(R.string.spares_title), null, Modifier.padding(horizontal = 6.dp))
        InkGroup {
            spares.forEachIndexed { index, spare ->
                var menu by remember(spare.key) { mutableStateOf(false) }
                Box {
                    Row(Modifier.fillMaxWidth().clickable(enabled = !saving, role = Role.Button) { menu = true }.heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${index + 1}", style = InkType.Row.copy(color = Ink.Muted), modifier = Modifier.padding(end = 14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(modelName(spare.model).ifBlank { spare.provider }, style = InkType.Row, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(providers.firstOrNull { it.slug == spare.provider }?.name ?: spare.provider, style = InkType.Label.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Rounded.MoreHoriz, null, tint = Ink.Faint, modifier = Modifier.size(22.dp))
                    }
                    InkMenu(menu, onDismiss = { menu = false }) {
                        if (index > 0) InkMenuRow(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.spares_earlier)) { menu = false; onChange(moved(spares, index, index - 1)) }
                        if (index < spares.size - 1) InkMenuRow(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.spares_later)) { menu = false; onChange(moved(spares, index, index + 1)) }
                        InkMenuRow(Icons.Rounded.DeleteOutline, stringResource(R.string.spares_remove), danger = true) { menu = false; onChange(spares - spare) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().clickable(enabled = !saving, role = Role.Button, onClick = onAdd).heightIn(min = 54.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Add, null, tint = Ink.Accent, modifier = Modifier.size(20.dp))
                Text(stringResource(R.string.spares_add), style = InkType.Row.copy(color = Ink.Accent), modifier = Modifier.padding(start = 12.dp))
            }
        }
        Text(stringResource(R.string.spares_note), style = InkType.Label.copy(fontSize = 13.sp), modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
    }
}

/** What the bot is told about itself before every chat (its SOUL.md), to read and rewrite. */
@Composable
private fun ColumnScope.SoulPage(view: BotView, onBack: () -> Unit, actions: BotActions) {
    val saved = view.detail?.soul
    var text by rememberSaveable(view.profile) { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val changed = text != null && saved != null && text != saved
    val leave = { if (changed) leaving = true else onBack() }
    BackHandler(enabled = changed) { leaving = true }
    PaneHeader(stringResource(R.string.bot_soul), onBack = leave) {
        if (changed) PillButton(stringResource(if (BotView.SOUL in view.saving) R.string.bot_saving else R.string.menu_cron_edit_schedule_save), filled = true) { text?.let(actions.onSoul) }
    }
    Notice(view.notice, actions.onNoticeShown)
    when {
        saved == null && view.failed -> EmptyState(stringResource(R.string.menu_load_failed), actionLabel = stringResource(R.string.assistant_action_retry_short), onAction = { actions.onRefresh(Pane.BOT_SOUL) })
        saved == null -> Loading()
        else -> {
            Text(stringResource(R.string.bot_soul_note), style = InkType.Label, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
            Box(Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp).clip(BlockShape).background(Ink.Fill).padding(horizontal = 18.dp, vertical = 14.dp)) {
                val shown = text ?: saved
                val label = stringResource(R.string.bot_soul)
                if (shown.isEmpty()) Text(stringResource(R.string.bot_soul_hint), style = InkType.Body.copy(color = Ink.Muted))
                BasicTextField(shown, { text = it }, textStyle = InkType.Body.copy(fontSize = 15.sp, lineHeight = 23.sp), cursorBrush = SolidColor(Ink.Accent), modifier = Modifier.fillMaxSize().semantics { contentDescription = label })
            }
        }
    }
    if (leaving) ConfirmDialog(
        stringResource(R.string.bot_unsaved_title), stringResource(R.string.bot_unsaved_body), stringResource(R.string.bot_unsaved_leave), onDismiss = { leaving = false }, danger = true,
    ) {
        leaving = false
        text = null
        onBack()
    }
}

@Composable
private fun ColumnScope.MemoryPage(view: BotView, actions: BotActions) {
    var opened by remember(view.profile) { mutableStateOf<BotMemory?>(null) }
    Pages(view.memories.rows, view.memories.loading, view.memories.failed, stringResource(R.string.bot_memory_empty), { actions.onRefresh(Pane.BOT_MEMORY) }) { memories ->
        listOf(false to R.string.bot_memory_learned, true to R.string.bot_memory_user).forEach { (user, title) ->
            val rows = memories.filter { it.aboutUser == user }
            if (rows.isNotEmpty()) {
                item(key = "title-$user") { SectionTitle(stringResource(title), "${rows.size}", Modifier.padding(horizontal = 6.dp)) }
                items(rows, key = { it.id }) { memory ->
                    Text(
                        memory.text, style = InkType.Body.copy(fontSize = 15.sp, lineHeight = 22.sp), maxLines = 5, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(BlockShape).background(Ink.Fill).clickable(role = Role.Button) { opened = memory }.padding(horizontal = 18.dp, vertical = 14.dp),
                    )
                }
            }
        }
        item(key = "note") { Text(stringResource(R.string.bot_memory_note), style = InkType.Label, modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)) }
    }
    opened?.let { memory ->
        var full by remember(memory) { mutableStateOf(memory.text.takeUnless { memory.cut }) }
        var gone by remember(memory) { mutableStateOf(false) }
        LaunchedEffect(memory) { if (memory.cut) actions.onReadMemory(memory) { if (it != null) full = it else gone = true } }
        var forgetting by remember(memory) { mutableStateOf(false) }
        val whole = full
        when {
            forgetting -> ConfirmDialog(stringResource(R.string.bot_memory_forget_title), memory.text.take(160), stringResource(R.string.bot_memory_forget), onDismiss = { opened = null }, danger = true) {
                opened = null
                actions.onForget(memory)
            }
            whole != null -> TextDialog(stringResource(R.string.bot_memory_edit), whole, lines = 8, blank = false, onDismiss = { opened = null }, onRemove = { forgetting = true }) {
                opened = null
                actions.onSaveMemory(memory, it)
            }
            else -> InkDialog({ opened = null }) {
                if (gone) Text(stringResource(R.string.menu_load_failed), style = InkType.Label) else LoadingIndicator()
                PillButton(stringResource(R.string.media_close_cd), filled = false, modifier = Modifier.fillMaxWidth()) { opened = null }
            }
        }
    }
}

@Composable
private fun ColumnScope.UsagePage(view: BotView, actions: BotActions) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(7, 30, 90).forEach { days -> Choice(stringResource(R.string.bot_usage_days, days), days == view.usageDays) { actions.onUsageDays(days) } }
    }
    Pages(view.usage.rows, view.usage.loading, view.usage.failed, stringResource(R.string.bot_usage_empty), { actions.onRefresh(Pane.BOT_USAGE) }) { rows ->
        val usage = rows.first()
        item(key = "totals") {
            InkGroup {
                InkFact(stringResource(R.string.bot_usage_chats), grouped(usage.chats))
                InkFact(stringResource(R.string.bot_usage_calls), grouped(usage.calls))
                InkFact(stringResource(R.string.bot_usage_read), tokens(usage.read))
                InkFact(stringResource(R.string.bot_usage_written), tokens(usage.written))
                if (usage.cost > 0) InkFact(stringResource(R.string.bot_usage_cost), String.format(java.util.Locale.US, "$%,.2f", usage.cost))
            }
        }
        if (usage.models.isNotEmpty()) {
            item(key = "models-title") { SectionTitle(stringResource(R.string.bot_usage_by_model), null, Modifier.padding(start = 6.dp, top = 14.dp)) }
            item(key = "models") { InkGroup { usage.models.take(20).forEach { InkFact(modelName(it.model), tokens(it.tokens), it.provider) } } }
        }
        item(key = "note") { Text(stringResource(R.string.bot_usage_note), style = InkType.Label, modifier = Modifier.padding(horizontal = 6.dp, vertical = 16.dp)) }
    }
}

private fun grouped(value: Long): String = String.format(java.util.Locale.US, "%,d", value)

/** 1234567 reads 123만, 12345 reads 1.2만. */
internal fun tokens(value: Long): String = when {
    value >= 100_000_000 -> String.format(java.util.Locale.US, "%.1f억", value / 100_000_000.0)
    value >= 1_000_000 -> grouped(value / 10_000) + "만"
    value >= 10_000 -> String.format(java.util.Locale.US, "%.1f만", value / 10_000.0)
    else -> grouped(value)
}

@Composable
private fun McpSheet(row: BotSwitch, tried: McpTry?, actions: BotActions, onWeb: () -> Unit, onDismiss: () -> Unit) {
    var removing by remember { mutableStateOf(false) }
    if (removing) {
        ConfirmDialog(stringResource(R.string.bot_mcp_remove_title, row.title), stringResource(R.string.bot_mcp_remove_body), stringResource(R.string.bot_mcp_remove), onDismiss = onDismiss, danger = true) {
            onDismiss()
            actions.onRemoveMcp(row)
        }
        return
    }
    InkSheet(onDismiss) {
        Text(row.title, style = InkType.Title, modifier = Modifier.padding(start = 6.dp))
        row.detail?.let { Text(it, style = InkType.Label, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, top = 2.dp)) }
        val state = when {
            tried == null -> null
            tried.running -> stringResource(R.string.bot_mcp_trying)
            tried.tools != null -> stringResource(R.string.bot_mcp_works, tried.tools.size) + tried.tools.take(12).joinToString(", ", prefix = "\n").trimEnd()
            else -> stringResource(R.string.bot_mcp_fails, tried.error.orEmpty())
        }
        if (state != null) Text(
            state, style = InkType.Label.copy(color = if (tried?.error != null) Ink.Red else Ink.Text), maxLines = 8, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clip(BlockShape).background(Ink.Fill).padding(horizontal = 18.dp, vertical = 13.dp),
        )
        InkGroup(Modifier.padding(top = 12.dp)) {
            InkRow(Icons.Rounded.Cable, stringResource(R.string.bot_mcp_try), onClick = { actions.onTryMcp(row) })
            if (row.signIn) InkRow(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.bot_mcp_sign_in), stringResource(R.string.bot_mcp_sign_in_detail), onClick = { onDismiss(); onWeb() })
            if (row.removable) InkRow(Icons.Rounded.DeleteOutline, stringResource(R.string.bot_mcp_remove), danger = true, onClick = { removing = true })
        }
        if (!row.removable) Text(stringResource(R.string.bot_mcp_from_plugin), style = InkType.Meta, modifier = Modifier.padding(start = 6.dp, top = 12.dp))
    }
}

@Composable
private fun McpDialog(saving: Boolean, onDismiss: () -> Unit, onAdd: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    // Kept in memory only, and gone with the dialog.
    var token by remember { mutableStateOf("") }
    val ready = name.isNotBlank() && BotProtocol.mcpAddress(address) != null && !saving
    InkDialog(onDismiss) {
        Text(stringResource(R.string.bot_mcp_add), style = InkType.Title)
        Field(name, { name = it.take(60) }, stringResource(R.string.bot_mcp_name_hint))
        Field(address, { address = it }, stringResource(R.string.bot_mcp_address_hint), KeyboardType.Uri)
        Field(token, { token = it }, stringResource(R.string.bot_mcp_token_hint), KeyboardType.Password, secret = true)
        Text(stringResource(R.string.bot_mcp_add_note), style = InkType.Meta)
        DialogButtons(stringResource(if (saving) R.string.bot_saving else R.string.bot_mcp_add_confirm), ready, onDismiss) { onAdd(name, address, token) }
    }
}

/** One text to change. [blank] says whether it may be left empty; [onRemove] offers to take the whole thing away. */
@Composable
internal fun TextDialog(title: String, current: String, lines: Int = 1, max: Int = 20_000, blank: Boolean = true, onDismiss: () -> Unit, onRemove: (() -> Unit)? = null, onSave: (String) -> Unit) {
    var text by rememberSaveable(current) { mutableStateOf(current) }
    val ready = text.trim() != current.trim() && (blank || text.isNotBlank())
    InkDialog(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = InkType.Title, modifier = Modifier.weight(1f))
            if (onRemove != null) RoundIcon(Icons.Rounded.DeleteOutline, stringResource(R.string.bot_memory_forget), onClick = onRemove)
        }
        Field(text, { text = it.take(max) }, "", lines = lines)
        DialogButtons(stringResource(R.string.menu_cron_edit_schedule_save), ready, onDismiss) { onSave(text.trim()) }
    }
}

@Composable
internal fun DialogButtons(confirm: String, ready: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(stringResource(R.string.chat_action_cancel), filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
        PillButton(confirm, filled = true, modifier = Modifier.weight(1f), enabled = ready, onClick = onConfirm)
    }
}

@Composable
internal fun Field(value: String, onValue: (String) -> Unit, hint: String, keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false, lines: Int = 1, short: Boolean = false) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (Ink.dark) Ink.Raised else Ink.Fill).padding(horizontal = 16.dp, vertical = 14.dp)) {
        if (value.isEmpty()) Text(hint, style = InkType.Body.copy(color = Ink.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicTextField(
            value, onValue, singleLine = lines == 1, minLines = if (lines > 1 && !short) 3 else 1, maxLines = lines, textStyle = InkType.Body, cursorBrush = SolidColor(Ink.Accent),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = if (secret || keyboard == KeyboardType.Uri) false else null),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        )
    }
}

/** From this many rows on, a list can be searched. */
private const val SEARCH_FROM = 8
