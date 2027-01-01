package com.hermeswebui.android.assistant

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import com.hermeswebui.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The screens of the native app. Back goes from a menu's own screen to the menu, then to the chats. */
internal enum class Pane {
    LIST, CHAT, ROOM, MENU, THEME, FONT, CRON, INSTALL, ARCHIVE, KANBAN, ARTIFACTS,
    BOT, BOT_MODEL, BOT_PROVIDERS, BOT_SKILLS, BOT_CHANNELS, BOT_PLUGINS, BOT_MCP, BOT_PROJECTS, BOT_CRON, BOT_ARTIFACTS, BOT_KANBAN, BOT_SOUL, BOT_MEMORY, BOT_USAGE, BOT_TOOLS;

    /** Whether it is a bot's page or one under it. */
    val ofBot: Boolean get() = this >= BOT

    /** Where back leads. A bot's own page goes back to where it was opened, which only its opener knows. */
    val parent: Pane get() = if (this > BOT) BOT else if (this == MENU) LIST else MENU

    /** How deep the page lies: a deeper one comes in over the one before. */
    val depth: Int get() = if (this > BOT) 2 else if (this > MENU) 1 else 0
}

/** Whether the app icon opens the native chats instead of the Webapp page. It always does; only the tests of the page turn it off. */
object NativeHome {
    private const val PREFS = "hermes_chats_home"
    /** Not the key of the switch there once was: whoever had turned it off could not turn it on again. */
    private const val KEY = "chats_are_home"

    fun enabled(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    @androidx.annotation.VisibleForTesting
    fun set(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply()
    }
}

internal data class MenuView(
    val fonts: Listing<FontChoice>,
    val cron: Listing<CronJob>,
    val cronRuns: Listing<CronRun> = Listing(),
    val plugins: Listing<Installable>,
    val mcpCatalog: Listing<Installable>,
    val installing: Set<String>,
    val archived: Listing<ChatRow>,
    val notice: String?,
)

internal class MenuActions(
    val onPane: (Pane) -> Unit,
    val onPickFont: (FontChoice?) -> Unit,
    val onCronPaused: (CronJob, Boolean) -> Unit,
    val onCronRun: (CronJob) -> Unit,
    val onCronRuns: (CronJob) -> Unit,
    val onCronRunsClose: () -> Unit,
    val onCronDelete: (CronJob) -> Unit,
    val onCronEditSchedule: (CronJob, String) -> Unit,
    val onInstall: (Installable) -> Unit,
    val onUnarchive: (ChatRow) -> Unit,
    val onRefresh: (Pane) -> Unit,
    val onAppSettings: () -> Unit,
    val onWebapp: () -> Unit,
    /** Opens the voice-call settings (key, voice, tone). */
    val onVoiceSettings: () -> Unit,
    /** Re-reads the chat list; the header no longer carries a refresh button of its own. */
    val onRefreshChats: () -> Unit,
    val onNoticeShown: () -> Unit,
)

@Composable
internal fun ColumnScope.MenuPanes(pane: Pane, view: MenuView, actions: MenuActions, bot: BotPageModel = BotPageModel(BotView()), botActions: BotActions = BotActions(), work: WorkPages = WorkPages()) {
    if (pane.ofBot) return BotPanes(pane, bot, view, actions, botActions, work)
    when (pane) {
        Pane.MENU -> {
            PaneHeader(stringResource(R.string.menu_title), onBack = { actions.onPane(Pane.LIST) })
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
                item(contentType = "header") { SectionTitle("Hermes", null, Modifier.padding(horizontal = 6.dp)) }
                item(contentType = "group") {
                    InkGroup {
                        InkRow(Icons.Rounded.ViewKanban, stringResource(R.string.kanban_title), stringResource(R.string.kanban_detail), onClick = { actions.onPane(Pane.KANBAN) }) { Chevron() }
                        InkRow(Icons.Rounded.PhotoLibrary, stringResource(R.string.artifacts_title), stringResource(R.string.artifacts_detail), onClick = { actions.onPane(Pane.ARTIFACTS) }) { Chevron() }
                        InkRow(Icons.Rounded.Schedule, stringResource(R.string.menu_cron_title), stringResource(R.string.menu_cron_detail), onClick = { actions.onPane(Pane.CRON) }) { Chevron() }
                        InkRow(Icons.Rounded.SmartToy, stringResource(R.string.bot_settings), stringResource(R.string.bot_settings_detail), onClick = { botActions.onOpen(null) }) { Chevron() }
                        InkRow(Icons.Rounded.Download, stringResource(R.string.menu_install_title), stringResource(R.string.menu_install_detail), onClick = { actions.onPane(Pane.INSTALL) }) { Chevron() }
                        InkRow(Icons.Rounded.Archive, stringResource(R.string.menu_archive_title), stringResource(R.string.menu_archive_detail), onClick = { actions.onPane(Pane.ARCHIVE) }) { Chevron() }
                        InkRow(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_chats_title), stringResource(R.string.menu_refresh_chats_detail), onClick = actions.onRefreshChats)
                    }
                }
                item(contentType = "header") { SectionTitle(stringResource(R.string.menu_section_app), null, Modifier.padding(start = 6.dp, end = 6.dp, top = 16.dp)) }
                item(contentType = "group") {
                    InkGroup {
                        InkRow(Icons.Rounded.Palette, stringResource(R.string.menu_theme_title), stringResource(HermesThemes.current.label) + " · " + stringResource(HermesThemes.brightness.label), onClick = { actions.onPane(Pane.THEME) }) { Chevron() }
                        InkRow(Icons.Rounded.TextFields, stringResource(R.string.menu_font_title), HermesFonts.pickedLabel(LocalContext.current) ?: stringResource(R.string.menu_font_default), onClick = { actions.onPane(Pane.FONT) }) { Chevron() }
                        InkRow(Icons.Rounded.Mic, stringResource(R.string.menu_voice_title), stringResource(R.string.menu_voice_detail), onClick = actions.onVoiceSettings) { Chevron() }
                        InkRow(Icons.Rounded.Notifications, stringResource(R.string.menu_app_settings_title), stringResource(R.string.menu_app_settings_detail), onClick = actions.onAppSettings) { Chevron() }
                    }
                }
            }
        }
        Pane.THEME -> {
            PaneHeader(stringResource(R.string.menu_theme_title), onBack = { actions.onPane(Pane.MENU) })
            val context = LocalContext.current
            Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                InkTheme.entries.forEach { theme -> ThemeCard(theme, HermesThemes.current == theme, Modifier.weight(1f)) { HermesThemes.pick(context, theme) } }
            }
            Text(stringResource(R.string.brightness_title), style = InkType.Label, modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 8.dp))
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Brightness.entries.forEach { choice -> Choice(stringResource(choice.label), HermesThemes.brightness == choice) { HermesThemes.pick(context, choice) } }
            }
            Text(stringResource(R.string.menu_theme_note), style = InkType.Label, modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp))
            }
        }
        Pane.FONT -> {
            PaneHeader(stringResource(R.string.menu_font_title), onBack = { actions.onPane(Pane.MENU) })
            when {
                view.fonts.loading && view.fonts.rows.isEmpty() -> Loading()
                else -> LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), modifier = Modifier.fillMaxSize()) {
                    item(key = "default-font", contentType = "font") { FontRow(null, selected = HermesFonts.pickedId == null) { actions.onPickFont(null) } }
                    items(view.fonts.rows, key = { it.id }, contentType = { "font" }) { font ->
                        FontRow(font, selected = HermesFonts.pickedId == font.id) { actions.onPickFont(font) }
                    }
                    if (view.fonts.rows.isEmpty()) item(key = "no-fonts", contentType = "note") { Note(stringResource(R.string.menu_font_empty_note)) }
                }
            }
        }
        Pane.KANBAN -> KanbanPage(work.kanban, KanbanPeople(bot.bots, bot.avatar), only = null, onBack = { actions.onPane(Pane.MENU) }, work.kanbanActions)
        Pane.ARTIFACTS -> ArtifactsPage(work.artifacts, only = null, onBack = { actions.onPane(Pane.MENU) }, work.artifactActions)
        Pane.CRON -> CronPane(view.cron, view, actions, onBack = { actions.onPane(Pane.MENU) })
        Pane.INSTALL -> {
            PaneHeader(stringResource(R.string.menu_install_title), onBack = { actions.onPane(Pane.MENU) }) {
                RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd)) { actions.onRefresh(Pane.INSTALL) }
            }
            var query by rememberSaveable { mutableStateOf("") }
            SearchField(query, { query = it }, stringResource(R.string.menu_install_search_hint), Modifier.padding(horizontal = 16.dp).padding(top = 10.dp))
            Notice(view.notice, actions.onNoticeShown)
            val needle = query.trim()
            val plugins = remember(view.plugins, needle) {
                if (needle.isEmpty()) view.plugins else view.plugins.copy(rows = view.plugins.rows.filter {
                    it.title.contains(needle, true) || it.name.contains(needle, true) || it.detail.orEmpty().contains(needle, true) || it.source.orEmpty().contains(needle, true)
                })
            }
            val mcpCatalog = remember(view.mcpCatalog, needle) {
                if (needle.isEmpty()) view.mcpCatalog else view.mcpCatalog.copy(rows = view.mcpCatalog.rows.filter {
                    it.title.contains(needle, true) || it.name.contains(needle, true) || it.detail.orEmpty().contains(needle, true) || it.source.orEmpty().contains(needle, true)
                })
            }
            // A plugin is code that will run on the Hermes machine, so installing one is confirmed first.
            var asking by remember { mutableStateOf<Installable?>(null) }
            val pluginsTitle = stringResource(R.string.menu_section_plugins)
            val mcpTitle = stringResource(R.string.menu_section_mcp)
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), modifier = Modifier.fillMaxSize()) {
                catalog(pluginsTitle, plugins, view.installing, needle.isNotEmpty()) { asking = it }
                catalog(mcpTitle, mcpCatalog, view.installing, needle.isNotEmpty()) { asking = it }
            }
            asking?.let { item ->
                ConfirmDialog(
                    title = stringResource(R.string.menu_install_confirm_title, item.title),
                    body = stringResource(if (item.plugin) R.string.menu_install_confirm_plugin_body else R.string.menu_install_confirm_mcp_body) +
                        (item.source?.let { "\n\n$it" } ?: ""),
                    confirm = stringResource(R.string.menu_install_action),
                    onDismiss = { asking = null },
                ) {
                    asking = null
                    actions.onInstall(item)
                }
            }
        }
        Pane.ARCHIVE -> {
            PaneHeader(stringResource(R.string.menu_archive_title), onBack = { actions.onPane(Pane.MENU) }) {
                RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd)) { actions.onRefresh(Pane.ARCHIVE) }
            }
            Notice(view.notice, actions.onNoticeShown)
            when {
                view.archived.loading && view.archived.rows.isEmpty() -> Loading()
                view.archived.failed && view.archived.rows.isEmpty() -> EmptyState(stringResource(R.string.menu_archive_load_failed), actionLabel = stringResource(R.string.assistant_action_retry_short), onAction = { actions.onRefresh(Pane.ARCHIVE) })
                view.archived.rows.isEmpty() -> EmptyState(stringResource(R.string.menu_archive_empty))
                else -> {
                    RefreshStatusBanner(view.archived.loading, view.archived.failed, stringResource(R.string.menu_archive_refresh_failed))
                    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), modifier = Modifier.fillMaxSize()) {
                        items(view.archived.rows, key = { "${it.profile}/${it.id}" }) { row ->
                            val strings = rememberStringResolver()
                            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                val owner = bot.bots.firstOrNull { if (row.profile == null) it.own else it.name == row.profile }
                                BotAvatar((row.profile ?: owner?.name)?.let(bot.avatar), 46.dp, seed = row.profile?.takeUnless { row.defaultProfile })
                                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                                    Text(row.title ?: stringResource(R.string.chat_untitled), style = InkType.Row, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOfNotNull(row.profile?.let { owner?.title ?: it }, row.lastActiveAt?.let { ago(it, strings) }).joinToString(" · "), style = InkType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Box(Modifier.padding(start = 10.dp)) { RowPill(stringResource(R.string.menu_archive_unarchive)) { actions.onUnarchive(row) } }
                            }
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}

/** The scheduled jobs in [cron]: every bot's, or one bot's. */
@Composable
internal fun ColumnScope.CronPane(cron: Listing<CronJob>, view: MenuView, actions: MenuActions, onBack: () -> Unit) {
    PaneHeader(stringResource(R.string.menu_cron_title), onBack = onBack) { RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd)) { actions.onRefresh(Pane.CRON) } }
    Notice(view.notice, actions.onNoticeShown)
    var historyJob by remember { mutableStateOf<CronJob?>(null) }
    var editingJob by remember { mutableStateOf<CronJob?>(null) }
    var deletingJob by remember { mutableStateOf<CronJob?>(null) }
    when {
        cron.loading && cron.rows.isEmpty() -> Loading()
        cron.failed && cron.rows.isEmpty() -> EmptyState(stringResource(R.string.menu_cron_load_failed), actionLabel = stringResource(R.string.assistant_action_retry_short), onAction = { actions.onRefresh(Pane.CRON) })
        cron.rows.isEmpty() -> EmptyState(
            text = stringResource(R.string.menu_cron_empty_title),
            description = stringResource(R.string.menu_cron_empty_description),
            actionLabel = stringResource(R.string.menu_cron_action_new),
            onAction = actions.onWebapp,
        )
        else -> {
            RefreshStatusBanner(cron.loading, cron.failed, stringResource(R.string.menu_cron_refresh_failed))
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()) {
                items(cron.rows, key = { "${it.profile}/${it.id}" }) { job ->
                    CronRow(
                        job = job,
                        actions = actions,
                        onHistory = {
                            historyJob = job
                            actions.onCronRuns(job)
                        },
                        onEditSchedule = { editingJob = job },
                        onDelete = { deletingJob = job },
                    )
                }
            }
        }
    }
    historyJob?.let { job ->
        CronRunsDialog(
            job = job,
            runs = view.cronRuns,
            onRefresh = { actions.onCronRuns(job) },
            onDismiss = {
                historyJob = null
                actions.onCronRunsClose()
            },
        )
    }
    editingJob?.let { job ->
        CronScheduleDialog(
            job = job,
            onDismiss = { editingJob = null },
            onSave = { schedule ->
                editingJob = null
                actions.onCronEditSchedule(job, schedule)
            },
        )
    }
    deletingJob?.let { job ->
        ConfirmDialog(
            title = stringResource(R.string.menu_cron_delete_title),
            body = stringResource(R.string.menu_cron_delete_body, job.name),
            confirm = stringResource(R.string.menu_cron_delete_confirm),
            danger = true,
            onDismiss = { deletingJob = null },
        ) {
            deletingJob = null
            actions.onCronDelete(job)
        }
    }
}

/** A colour theme to pick, shown as a small conversation in its own colours. */
@Composable
private fun ThemeCard(theme: InkTheme, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val look = theme.palette(Ink.dark)
    Column(
        modifier.clip(BlockShape).background(if (selected) Ink.Fill else androidx.compose.ui.graphics.Color.Transparent)
            .selectable(selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick).padding(10.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(look.canvas).border(1.dp, look.hairline, RoundedCornerShape(16.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HermesMark(null, 38.dp, Modifier.align(Alignment.CenterHorizontally), ink = look.primary, onInk = look.onPrimary)
            Box(Modifier.align(Alignment.End).size(width = 74.dp, height = 24.dp).clip(CircleShape).background(look.mine))
            Box(Modifier.size(width = 96.dp, height = 40.dp).clip(RoundedCornerShape(14.dp)).background(look.fill))
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).clip(CircleShape).background(look.raised).border(1.dp, look.hairline, CircleShape).padding(5.dp), horizontalArrangement = Arrangement.End) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(look.primary))
            }
        }
        Row(Modifier.padding(start = 4.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(theme.label), style = InkType.Row, modifier = Modifier.weight(1f))
            if (selected) Icon(Icons.Rounded.Check, stringResource(R.string.chat_selected), tint = Ink.Text, modifier = Modifier.size(20.dp))
        }
        Text(stringResource(theme.detail), style = InkType.Label.copy(fontSize = 13.sp, lineHeight = 18.sp), modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp))
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.catalog(
    title: String, listing: Listing<Installable>, installing: Set<String>, searching: Boolean, onInstall: (Installable) -> Unit,
) {
    item(key = "catalog-$title") {
        SectionTitle(title, if (listing.rows.isNotEmpty()) stringResource(R.string.menu_catalog_installed_count, listing.rows.count { it.installed }, listing.rows.size) else null, Modifier.padding(top = 8.dp, start = 4.dp))
    }
    when {
        listing.loading && listing.rows.isEmpty() -> item(key = "catalog-load-$title") { Text(stringResource(R.string.menu_loading), style = InkType.Label, modifier = Modifier.padding(4.dp)) }
        listing.failed && listing.rows.isEmpty() -> item(key = "catalog-fail-$title") { Text(stringResource(R.string.menu_catalog_load_failed), style = InkType.Label, modifier = Modifier.padding(4.dp)) }
        listing.rows.isEmpty() -> item(key = "catalog-none-$title") { Text(stringResource(if (searching) R.string.menu_search_no_match else R.string.menu_catalog_empty), style = InkType.Label, modifier = Modifier.padding(4.dp)) }
        else -> {
            if (listing.loading) item(key = "catalog-refresh-$title") { Text(stringResource(R.string.menu_refreshing), style = InkType.Label, modifier = Modifier.padding(4.dp)) }
            else if (listing.failed) item(key = "catalog-refresh-fail-$title") { Text(stringResource(R.string.menu_catalog_refresh_failed), style = InkType.Label.copy(color = Ink.Red), modifier = Modifier.padding(4.dp)) }
            items(listing.rows.size, key = { "catalog-$title-${listing.rows[it].name}" }) { index ->
                CatalogRow(listing.rows[index], installing, onInstall)
            }
        }
    }
}

/** One thing to install: its initial on its own colour, what it does, and whether it is there. Where it comes from is said before installing. */
@Composable
private fun CatalogRow(item: Installable, installing: Set<String>, onInstall: (Installable) -> Unit) {
    val color = remember(item.name) { markLook(item.name).color ?: MarkColors.first() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = if (Ink.dark) 0.28f else 0.14f)), contentAlignment = Alignment.Center) {
            Text(item.title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·", style = InkType.Title.copy(color = if (Ink.dark) androidx.compose.ui.graphics.lerp(color, androidx.compose.ui.graphics.Color.White, 0.35f) else androidx.compose.ui.graphics.lerp(color, androidx.compose.ui.graphics.Color.Black, 0.5f)))
        }
        Column(Modifier.padding(start = 14.dp, end = 12.dp).weight(1f)) {
            Text(item.title, style = InkType.Row, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.detail?.let { Text(it, style = InkType.Label.copy(fontSize = 13.sp, lineHeight = 18.sp), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (!item.installed && item.blocked != null) Text(stringResource(R.string.menu_catalog_blocked, item.blocked), style = InkType.Meta.copy(color = Ink.Text), modifier = Modifier.padding(top = 3.dp))
        }
        when {
            item.installed -> RowPill(stringResource(R.string.menu_catalog_installed), Icons.Rounded.Check, good = true)
            item.name in installing -> {
                val label = stringResource(R.string.menu_catalog_installing)
                TypingDots(Modifier.padding(horizontal = 12.dp).semantics { contentDescription = label })
            }
            item.blocked != null -> Unit
            else -> RowPill(stringResource(R.string.menu_install_action)) { onInstall(item) }
        }
    }
}

/** A yes/no question over the screen, in the app's own style. */
@Composable
internal fun ConfirmDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, danger: Boolean = false, onConfirm: () -> Unit) {
    InkDialog(onDismiss) {
        Text(title, style = InkType.Title)
        Text(body, style = InkType.Body.copy(fontSize = 15.sp, lineHeight = 22.sp, color = Ink.Muted))
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.chat_action_cancel), filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
            PillButton(confirm, filled = true, modifier = Modifier.weight(1f), danger = danger, onClick = onConfirm)
        }
    }
}

@Composable
private fun CronRow(
    job: CronJob,
    actions: MenuActions,
    onHistory: () -> Unit,
    onEditSchedule: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clip(BlockShape).background(Ink.Fill).padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 10.dp)) {
        val pauseLabel = stringResource(if (job.paused) R.string.menu_cron_resume else R.string.menu_cron_pause)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(job.name, style = InkType.Row.copy(color = if (job.paused) Ink.Muted else Ink.Text), maxLines = 2, overflow = TextOverflow.Ellipsis)
                listOfNotNull(job.schedule, job.profile?.let { "@$it" }).joinToString(" · ").takeIf { it.isNotEmpty() }?.let { Text(it, style = InkType.Label, modifier = Modifier.padding(top = 1.dp)) }
            }
            Box(
                Modifier.padding(start = 10.dp).heightIn(min = 48.dp).clip(CircleShape)
                    .toggleable(!job.paused, role = androidx.compose.ui.semantics.Role.Switch) { actions.onCronPaused(job, !job.paused) }
                    .semantics { contentDescription = pauseLabel }.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) { InkToggle(!job.paused) }
        }
        val facts = listOfNotNull(
            stringResource(R.string.menu_cron_paused).takeIf { job.paused },
            job.nextRun?.let { stringResource(R.string.menu_cron_next_run, shortTime(it)) }.takeUnless { job.paused },
            job.lastRun?.let { stringResource(R.string.menu_cron_last_run, shortTime(it)) },
            job.lastStatus?.let { stringResource(R.string.menu_cron_last_status, it) },
        )
        if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = InkType.Meta, modifier = Modifier.padding(top = 4.dp, end = 6.dp))
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RowPill(stringResource(R.string.menu_cron_run_now)) { actions.onCronRun(job) }
            RowPill(stringResource(R.string.menu_cron_history), onClick = onHistory)
            Spacer(Modifier.weight(1f))
            Box {
                var more by remember { mutableStateOf(false) }
                RoundIcon(Icons.Rounded.MoreHoriz, stringResource(R.string.chat_action_more)) { more = true }
                InkMenu(more, onDismiss = { more = false }) {
                    InkMenuRow(Icons.Rounded.Edit, stringResource(R.string.menu_cron_edit_schedule)) { more = false; onEditSchedule() }
                    InkMenuRow(Icons.Rounded.DeleteOutline, stringResource(R.string.menu_cron_delete), danger = true) { more = false; onDelete() }
                }
            }
        }
    }
}

internal fun cronRunStatusRes(run: CronRun): Int {
    if (run.active) return R.string.menu_cron_run_status_running
    val upper = run.title?.trim()?.uppercase().orEmpty()
    return when {
        upper.startsWith("FAILED") -> R.string.menu_cron_run_status_failed
        upper.startsWith("CANCELLED") -> R.string.menu_cron_run_status_cancelled
        upper.startsWith("MISSED") -> R.string.menu_cron_run_status_missed
        else -> R.string.menu_cron_run_status_completed
    }
}

internal fun formatEpochRunTime(epochSeconds: Double?): String? {
    if (epochSeconds == null || epochSeconds <= 0.0) return null
    val millis = (epochSeconds * 1000.0).toLong()
    return java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(millis))
}

@Composable
private fun CronRunsDialog(
    job: CronJob,
    runs: Listing<CronRun>,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    InkDialog(onDismiss, Modifier.heightIn(max = 520.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.menu_cron_history_title, job.name),
                    style = InkType.Title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd), onClick = onRefresh)
            }
            when {
                runs.loading && runs.rows.isEmpty() -> {
                    Text(stringResource(R.string.menu_loading), style = InkType.Label)
                }
                runs.failed && runs.rows.isEmpty() -> {
                    Text(stringResource(R.string.menu_cron_history_load_failed), style = InkType.Label)
                }
                runs.rows.isEmpty() -> {
                    Text(stringResource(R.string.menu_cron_history_empty), style = InkType.Label)
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(runs.rows, key = { it.id }) { run ->
                            val statusText = stringResource(cronRunStatusRes(run))
                            val timeText = formatEpochRunTime(run.startedAt)
                            val summary = run.preview ?: run.title
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (Ink.dark) Ink.Raised else Ink.Fill)
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    listOfNotNull(statusText, timeText).joinToString(" · "),
                                    style = InkType.Label.copy(fontWeight = FontWeight.Medium, color = Ink.Text),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                summary?.let {
                                    Text(
                                        it,
                                        style = InkType.Meta,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            PillButton(
                stringResource(R.string.menu_cron_history_close),
                filled = false,
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss,
            )
    }
}

@Composable
private fun CronScheduleDialog(
    job: CronJob,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember(job.id) { mutableStateOf(job.scheduleExpr ?: job.schedule.orEmpty()) }
    InkDialog(onDismiss) {
        Column {
            Text(stringResource(R.string.menu_cron_edit_schedule_title), style = InkType.Title)
            Text(job.name, style = InkType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (Ink.dark) Ink.Raised else Ink.Fill).padding(horizontal = 16.dp, vertical = 14.dp)) {
            val hint = stringResource(R.string.menu_cron_edit_schedule_hint)
            if (value.isEmpty()) Text(hint, style = InkType.Body.copy(color = Ink.Muted))
            BasicTextField(value, { value = it }, singleLine = true, textStyle = InkType.Body, cursorBrush = SolidColor(Ink.Accent), modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint })
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.chat_action_cancel), filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
            PillButton(stringResource(R.string.menu_cron_edit_schedule_save), filled = true, modifier = Modifier.weight(1f)) {
                val trimmed = value.trim()
                if (trimmed.isNotEmpty()) onSave(trimmed)
            }
        }
    }
}

private val SHORT_TIME_REGEX = Regex("^\\d{4}-(\\d{2}-\\d{2})[T ](\\d{2}:\\d{2})")

/** `2026-11-16T09:00:00+09:00` as `11-16 09:00`. */
internal fun shortTime(iso: String): String =
    SHORT_TIME_REGEX.find(iso)?.let { "${it.groupValues[1]} ${it.groupValues[2]}" } ?: iso.take(16)

@Composable
private fun FontRow(font: FontChoice?, selected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current.applicationContext
    // Each name is drawn in its own font, read off the main thread.
    val family by produceState<FontFamily?>(null, font?.id) {
        value = font?.let { withContext(Dispatchers.IO) { HermesFonts.typeface(context, it.id) } }?.let(::FontFamily)
    }
    Row(
        Modifier.fillMaxWidth().clip(BlockShape).background(if (selected) Ink.Fill else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(font?.label ?: stringResource(R.string.menu_font_default), fontFamily = if (font == null) FontFamily.Default else family, fontSize = 17.sp, color = Ink.Text, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(stringResource(if (font == null) R.string.menu_font_default_preview else R.string.menu_font_sample_preview), fontFamily = if (font == null) FontFamily.Default else family,
                fontSize = 13.sp, color = Ink.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Rounded.Check, stringResource(R.string.chat_selected), tint = Ink.Text, modifier = Modifier.size(22.dp))
    }
}

@Composable
internal fun PaneHeader(title: String, onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.menu_back_cd), filled = true, onClick = onBack)
        Text(title, style = InkType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp, end = 8.dp).weight(1f))
        trailing()
    }
}

@Composable
internal fun Chevron() = Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Ink.Faint, modifier = Modifier.size(22.dp))

/** The search field every list of the native screens uses. [focused] opens it ready to type. */
@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, hint: String, modifier: Modifier = Modifier, focused: Boolean = false) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    if (focused) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).floating(CircleShape).padding(start = 16.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, tint = Ink.Muted, modifier = Modifier.size(21.dp))
        Box(Modifier.padding(start = 10.dp).weight(1f)) {
            if (query.isEmpty()) Text(hint, style = InkType.Body.copy(color = Ink.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(query, onQuery, singleLine = true, textStyle = InkType.Body,
                cursorBrush = SolidColor(Ink.Accent), modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = hint })
        }
        if (query.isNotEmpty()) Box(
            Modifier.size(48.dp).clip(CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button) { onQuery("") },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, stringResource(R.string.menu_search_clear_cd), tint = Ink.Muted, modifier = Modifier.size(18.dp)) }
    }
}

/**
 * A section's name over its rows, with an optional count beside it and an optional [action] at the far
 * end. With [onFold] the name itself folds the section away.
 */
@Composable
internal fun SectionTitle(
    title: String, count: String?, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {},
    folded: Boolean = false, onFold: (() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        val button = androidx.compose.ui.semantics.Role.Button
        val foldLabel = stringResource(if (folded) R.string.chat_section_unfold else R.string.chat_section_fold)
        Row(
            Modifier.heightIn(min = 44.dp).then(if (onFold != null) Modifier.clip(CircleShape).clickable(onClickLabel = foldLabel, role = button, onClick = onFold) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = InkType.Label.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            if (count != null) Text(count, style = InkType.Label.copy(fontSize = 13.sp), maxLines = 1, modifier = Modifier.padding(start = 6.dp))
            if (onFold != null) Icon(
                if (folded) Icons.AutoMirrored.Rounded.KeyboardArrowRight else Icons.Rounded.KeyboardArrowDown, null,
                tint = Ink.Faint, modifier = Modifier.padding(start = 4.dp, end = 8.dp).size(20.dp),
            )
        }
        if (action != null) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.trailing().heightIn(min = 44.dp).clip(CircleShape).clickable(role = button, onClick = onAction).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(action, style = InkType.Label.copy(fontWeight = FontWeight.Medium, color = Ink.Text), maxLines = 1)
            }
        }
    }
}

/** Inline status shown above a non-empty list while refreshing or when a refresh failed (F4). */
@Composable
internal fun RefreshStatusBanner(loading: Boolean, failed: Boolean, failureText: String) {
    when {
        loading -> Text(
            stringResource(R.string.menu_refreshing),
            style = InkType.Label,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        failed -> Text(
            failureText,
            style = InkType.Label.copy(color = Ink.Red),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
}

/** An empty list: a face ([seed] picks whose), a title, an optional line, and an optional main action. */
@Composable
internal fun EmptyState(
    text: String,
    description: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    seed: String? = null,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 56.dp, start = 32.dp, end = 32.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HermesMark(seed, 84.dp)
        Text(text, style = InkType.Title, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
        if (!description.isNullOrBlank()) {
            Text(description, style = InkType.Label.copy(fontSize = 15.sp, lineHeight = 21.sp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            PillButton(actionLabel, filled = true, modifier = Modifier.padding(top = 20.dp), onClick = onAction)
        }
    }
}

@Composable
internal fun ColumnScope.Loading() {
    Box(Modifier.fillMaxSize().padding(top = 40.dp), contentAlignment = Alignment.TopCenter) { LoadingIndicator() }
}

@Composable
private fun Note(text: String) {
    Text(text, style = InkType.Label, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp))
}

/** A line that reports the last action and clears itself. */
@Composable
internal fun Notice(text: String?, onShown: () -> Unit) {
    if (text == null) return
    LaunchedEffect(text) {
        delay(2_500)
        onShown()
    }
    Text(text, style = InkType.Label.copy(fontWeight = FontWeight.Medium, color = Ink.OnPrimary),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.Primary)
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 18.dp, vertical = 13.dp))
}
