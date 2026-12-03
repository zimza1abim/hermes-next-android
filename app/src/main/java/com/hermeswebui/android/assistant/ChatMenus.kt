package com.hermeswebui.android.assistant

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import com.hermeswebui.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The screens of the native app. Back goes from a menu's own screen to the menu, then to the chats. */
internal enum class Pane { LIST, CHAT, ROOM, MENU, FONT, CRON, CAPABILITIES, INSTALL, ARCHIVE }

/** Whether the app icon opens the native chats instead of the Webapp page. On by default. */
object NativeHome {
    private const val PREFS = "hermes_chats_home"
    private const val KEY = "native_home"

    fun enabled(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    fun set(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply()
    }
}

internal data class MenuView(
    val fonts: Listing<FontChoice>,
    val cron: Listing<CronJob>,
    val cronRuns: Listing<CronRun> = Listing(),
    val skills: Listing<Capability>,
    val toolsets: Listing<Capability>,
    val mcp: Listing<Capability>,
    val plugins: Listing<Installable>,
    val mcpCatalog: Listing<Installable>,
    val installing: Set<String>,
    val archived: Listing<ChatRow>,
    val notice: String?,
    val nativeHome: Boolean,
    /** Whose capabilities are listed: the open tab's bot, or the general profile. */
    val capabilitiesOf: String,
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
    val onNativeHome: (Boolean) -> Unit,
    val onNoticeShown: () -> Unit,
)

@Composable
internal fun ColumnScope.MenuPanes(pane: Pane, view: MenuView, actions: MenuActions) {
    when (pane) {
        Pane.MENU -> {
            PaneHeader(stringResource(R.string.menu_title), onBack = { actions.onPane(Pane.LIST) })
            LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), modifier = Modifier.fillMaxSize()) {
                item(contentType = "header") { SectionTitle("Hermes", null, Modifier.padding(start = 12.dp, top = 6.dp, bottom = 4.dp)) }
                item(contentType = "row") { MenuRow(Icons.Rounded.Schedule, stringResource(R.string.menu_cron_title), stringResource(R.string.menu_cron_detail)) { actions.onPane(Pane.CRON) } }
                item(contentType = "row") { MenuRow(Icons.Rounded.Extension, stringResource(R.string.menu_capabilities_title), stringResource(R.string.menu_capabilities_detail, view.capabilitiesOf)) { actions.onPane(Pane.CAPABILITIES) } }
                item(contentType = "row") { MenuRow(Icons.Rounded.Download, stringResource(R.string.menu_install_title), stringResource(R.string.menu_install_detail)) { actions.onPane(Pane.INSTALL) } }
                item(contentType = "row") { MenuRow(Icons.Rounded.Archive, stringResource(R.string.menu_archive_title), stringResource(R.string.menu_archive_detail)) { actions.onPane(Pane.ARCHIVE) } }
                item(contentType = "row") { MenuRow(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_chats_title), stringResource(R.string.menu_refresh_chats_detail), onClick = actions.onRefreshChats) }
                item(contentType = "header") { SectionTitle(stringResource(R.string.menu_section_app), null, Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp)) }
                item(contentType = "row") { MenuRow(Icons.Rounded.TextFields, stringResource(R.string.menu_font_title), HermesFonts.pickedLabel(LocalContext.current) ?: stringResource(R.string.menu_font_default)) { actions.onPane(Pane.FONT) } }
                item(contentType = "row") { MenuRow(Icons.Rounded.Mic, stringResource(R.string.menu_voice_title), stringResource(R.string.menu_voice_detail), onClick = actions.onVoiceSettings) }
                item(contentType = "row") { MenuRow(Icons.Rounded.Notifications, stringResource(R.string.menu_app_settings_title), stringResource(R.string.menu_app_settings_detail), onClick = actions.onAppSettings) }
                item(contentType = "row") { MenuRow(Icons.Rounded.Language, stringResource(R.string.menu_webapp_title), stringResource(R.string.menu_webapp_detail), onClick = actions.onWebapp) }
                item(contentType = "row") {
                    MenuRow(
                        Icons.Rounded.Home,
                        stringResource(R.string.menu_native_home_title),
                        stringResource(if (view.nativeHome) R.string.menu_native_home_on else R.string.menu_native_home_off),
                        trailing = { Toggle(view.nativeHome) },
                    ) { actions.onNativeHome(!view.nativeHome) }
                }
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
        Pane.CRON -> {
            PaneHeader(stringResource(R.string.menu_cron_title), onBack = { actions.onPane(Pane.MENU) }) { RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd)) { actions.onRefresh(Pane.CRON) } }
            Notice(view.notice, actions.onNoticeShown)
            var historyJob by remember { mutableStateOf<CronJob?>(null) }
            var editingJob by remember { mutableStateOf<CronJob?>(null) }
            var deletingJob by remember { mutableStateOf<CronJob?>(null) }
            when {
                view.cron.loading && view.cron.rows.isEmpty() -> Loading()
                view.cron.failed && view.cron.rows.isEmpty() -> EmptyState(stringResource(R.string.menu_cron_load_failed))
                view.cron.rows.isEmpty() -> EmptyState(
                    text = stringResource(R.string.menu_cron_empty_title),
                    description = stringResource(R.string.menu_cron_empty_description),
                    actionLabel = stringResource(R.string.menu_cron_action_new),
                    onAction = actions.onWebapp,
                )
                else -> {
                    RefreshStatusBanner(view.cron.loading, view.cron.failed, stringResource(R.string.menu_cron_refresh_failed))
                    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()) {
                        items(view.cron.rows, key = { "${it.profile}/${it.id}" }) { job ->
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
                    onDismiss = { deletingJob = null },
                ) {
                    deletingJob = null
                    actions.onCronDelete(job)
                }
            }
        }
        Pane.CAPABILITIES -> {
            PaneHeader(stringResource(R.string.menu_capabilities_title), onBack = { actions.onPane(Pane.MENU) }) {
                RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd)) { actions.onRefresh(Pane.CAPABILITIES) }
            }
            var query by rememberSaveable { mutableStateOf("") }
            SearchField(query, { query = it }, stringResource(R.string.menu_capabilities_search_hint), Modifier.padding(horizontal = 16.dp).padding(top = 8.dp))
            val needle = query.trim()
            val toolsets = remember(view.toolsets, needle) {
                if (needle.isEmpty()) view.toolsets
                else view.toolsets.copy(rows = view.toolsets.rows.filter { it.name.contains(needle, true) || it.detail.orEmpty().contains(needle, true) })
            }
            val mcp = remember(view.mcp, needle) {
                if (needle.isEmpty()) view.mcp
                else view.mcp.copy(rows = view.mcp.rows.filter { it.name.contains(needle, true) || it.detail.orEmpty().contains(needle, true) })
            }
            val skills = remember(view.skills, needle) {
                if (needle.isEmpty()) view.skills
                else view.skills.copy(rows = view.skills.rows.filter { it.name.contains(needle, true) || it.detail.orEmpty().contains(needle, true) })
            }
            val toolsetsTitle = stringResource(R.string.menu_section_toolsets)
            val mcpTitle = stringResource(R.string.menu_section_mcp)
            val skillsTitle = stringResource(R.string.menu_section_skills)
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), modifier = Modifier.fillMaxSize()) {
                section(toolsetsTitle, toolsets, needle.isNotEmpty())
                section(mcpTitle, mcp, needle.isNotEmpty())
                section(skillsTitle, skills, needle.isNotEmpty())
            }
        }
        Pane.INSTALL -> {
            PaneHeader(stringResource(R.string.menu_install_title), onBack = { actions.onPane(Pane.MENU) }) {
                RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd)) { actions.onRefresh(Pane.INSTALL) }
            }
            var query by rememberSaveable { mutableStateOf("") }
            SearchField(query, { query = it }, stringResource(R.string.menu_install_search_hint), Modifier.padding(horizontal = 16.dp).padding(top = 8.dp))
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
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()) {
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
                view.archived.failed && view.archived.rows.isEmpty() -> EmptyState(stringResource(R.string.menu_archive_load_failed))
                view.archived.rows.isEmpty() -> EmptyState(stringResource(R.string.menu_archive_empty))
                else -> {
                    RefreshStatusBanner(view.archived.loading, view.archived.failed, stringResource(R.string.menu_archive_refresh_failed))
                    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), modifier = Modifier.fillMaxSize()) {
                        items(view.archived.rows, key = { "${it.profile}/${it.id}" }) { row ->
                            val strings = rememberStringResolver()
                            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.title ?: stringResource(R.string.chat_untitled), style = RoseType.Body.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOfNotNull(row.profile?.let { "@$it" }, row.lastActiveAt?.let { ago(it, strings) }).joinToString(" · "), style = RoseType.Label, maxLines = 1)
                                }
                                PillButton(stringResource(R.string.menu_archive_unarchive), filled = false, modifier = Modifier.padding(start = 10.dp)) { actions.onUnarchive(row) }
                            }
                        }
                    }
                }
            }
        }
        Pane.LIST, Pane.CHAT, Pane.ROOM -> Unit
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.catalog(
    title: String, listing: Listing<Installable>, installing: Set<String>, searching: Boolean, onInstall: (Installable) -> Unit,
) {
    item(key = "catalog-$title") {
        SectionTitle(title, if (listing.rows.isNotEmpty()) stringResource(R.string.menu_catalog_installed_count, listing.rows.count { it.installed }, listing.rows.size) else null, Modifier.padding(top = 8.dp, start = 4.dp))
    }
    when {
        listing.loading && listing.rows.isEmpty() -> item(key = "catalog-load-$title") { Text(stringResource(R.string.menu_loading), style = RoseType.Label, modifier = Modifier.padding(4.dp)) }
        listing.failed && listing.rows.isEmpty() -> item(key = "catalog-fail-$title") { Text(stringResource(R.string.menu_catalog_load_failed), style = RoseType.Label, modifier = Modifier.padding(4.dp)) }
        listing.rows.isEmpty() -> item(key = "catalog-none-$title") { Text(stringResource(if (searching) R.string.menu_search_no_match else R.string.menu_catalog_empty), style = RoseType.Label, modifier = Modifier.padding(4.dp)) }
        else -> {
            if (listing.loading) item(key = "catalog-refresh-$title") { Text(stringResource(R.string.menu_refreshing), style = RoseType.Label, modifier = Modifier.padding(4.dp)) }
            else if (listing.failed) item(key = "catalog-refresh-fail-$title") { Text(stringResource(R.string.menu_catalog_refresh_failed), style = RoseType.Label.copy(color = Rose.ChipText), modifier = Modifier.padding(4.dp)) }
            items(listing.rows.size, key = { "catalog-$title-${listing.rows[it].name}" }) { index ->
                val item = listing.rows[index]
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Rose.Field).border(1.dp, Rose.Border, RoundedCornerShape(20.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(item.title, style = RoseType.Body.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    item.detail?.let { Text(it, style = RoseType.Label, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                    item.source?.let { Text(it, style = RoseType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        when {
                            item.installed -> Text(stringResource(R.string.menu_catalog_installed), style = RoseType.Label.copy(color = Rose.Online))
                            item.name in installing -> Text(stringResource(R.string.menu_catalog_installing), style = RoseType.Label)
                            item.blocked != null -> Text(stringResource(R.string.menu_catalog_blocked, item.blocked), style = RoseType.Label)
                            else -> PillButton(stringResource(R.string.menu_install_action), filled = true) { onInstall(item) }
                        }
                    }
                }
            }
        }
    }
}

/** A yes/no question over the screen, in the app's own style. */
@Composable
internal fun ConfirmDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Rose.Panel).border(1.dp, Rose.Border, RoundedCornerShape(26.dp)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = RoseType.Body.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
            Text(body, style = RoseType.Body.copy(fontSize = 14.5.sp, lineHeight = 22.sp))
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(R.string.chat_action_cancel), filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                PillButton(confirm, filled = true, modifier = Modifier.weight(1f), onClick = onConfirm)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: String, listing: Listing<Capability>, searching: Boolean) {
    item(key = "head-$title") {
        SectionTitle(title, if (listing.rows.isNotEmpty()) stringResource(R.string.menu_capabilities_enabled_count, listing.rows.count { it.enabled }, listing.rows.size) else null, Modifier.padding(top = 14.dp, bottom = 6.dp, start = 4.dp))
    }
    when {
        listing.loading && listing.rows.isEmpty() -> item(key = "load-$title", contentType = "status") { Text(stringResource(R.string.menu_loading), style = RoseType.Label, modifier = Modifier.padding(4.dp)) }
        listing.failed && listing.rows.isEmpty() -> item(key = "fail-$title", contentType = "status") { Text(stringResource(R.string.menu_load_failed), style = RoseType.Label, modifier = Modifier.padding(4.dp)) }
        listing.rows.isEmpty() -> item(key = "none-$title", contentType = "status") { Text(stringResource(if (searching) R.string.menu_search_no_match else R.string.menu_empty_none), style = RoseType.Label, modifier = Modifier.padding(4.dp)) }
        else -> {
            if (listing.loading) item(key = "refresh-$title", contentType = "status") { Text(stringResource(R.string.menu_refreshing), style = RoseType.Label, modifier = Modifier.padding(4.dp)) }
            else if (listing.failed) item(key = "refresh-fail-$title", contentType = "status") { Text(stringResource(R.string.menu_refresh_failed), style = RoseType.Label.copy(color = Rose.ChipText), modifier = Modifier.padding(4.dp)) }
            val keys = stableCapabilityKeys(title, listing.rows)
            items(listing.rows.size, key = { keys[it] }, contentType = { "capability" }) { index -> CapabilityRow(listing.rows[index]) }
        }
    }
}

internal fun stableCapabilityKeys(title: String, rows: List<Capability>): List<String> {
    val seen = HashMap<String, Int>(rows.size)
    return rows.map { row ->
        val base = "$title:${row.name}:${row.note.orEmpty()}"
        val count = seen.getOrDefault(base, 0)
        seen[base] = count + 1
        if (count == 0) base else "$base#$count"
    }
}

@Composable
private fun CapabilityRow(row: Capability) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (row.enabled) Rose.Online else Rose.Border))
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.name, style = RoseType.Body.copy(fontSize = 15.sp, color = if (row.enabled) Rose.Text else Rose.Muted), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                row.note?.let { Text("  $it", style = RoseType.Meta, maxLines = 1) }
            }
            row.detail?.let { Text(it, style = RoseType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis) }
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
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Rose.Field).border(1.dp, Rose.Border, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (job.paused) Rose.Border else Rose.Online))
            Text(job.name, style = RoseType.Body.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp).weight(1f))
        }
        val facts = listOfNotNull(
            job.profile?.let { "@$it" },
            job.schedule,
            job.nextRun?.let { stringResource(R.string.menu_cron_next_run, shortTime(it)) }.takeUnless { job.paused },
            job.lastRun?.let { stringResource(R.string.menu_cron_last_run, shortTime(it)) },
            job.lastStatus?.let { stringResource(R.string.menu_cron_last_status, it) },
            stringResource(R.string.menu_cron_paused).takeIf { job.paused },
        )
        if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = RoseType.Label)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.menu_cron_run_now), filled = false) { actions.onCronRun(job) }
            PillButton(stringResource(if (job.paused) R.string.menu_cron_resume else R.string.menu_cron_pause), filled = false) { actions.onCronPaused(job, !job.paused) }
            PillButton(stringResource(R.string.menu_cron_history), filled = false, onClick = onHistory)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.menu_cron_edit_schedule), filled = false, onClick = onEditSchedule)
            PillButton(stringResource(R.string.menu_cron_delete), filled = false, onClick = onDelete)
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
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Rose.Panel)
                .border(1.dp, Rose.Border, RoundedCornerShape(26.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.menu_cron_history_title, job.name),
                    style = RoseType.Body.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd), onClick = onRefresh)
            }
            when {
                runs.loading && runs.rows.isEmpty() -> {
                    Text(stringResource(R.string.menu_loading), style = RoseType.Label)
                }
                runs.failed && runs.rows.isEmpty() -> {
                    Text(stringResource(R.string.menu_cron_history_load_failed), style = RoseType.Label)
                }
                runs.rows.isEmpty() -> {
                    Text(stringResource(R.string.menu_cron_history_empty), style = RoseType.Label)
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
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Rose.Field)
                                    .border(1.dp, Rose.Border, RoundedCornerShape(14.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    listOfNotNull(statusText, timeText).joinToString(" · "),
                                    style = RoseType.Label.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                summary?.let {
                                    Text(
                                        it,
                                        style = RoseType.Meta,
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
}

@Composable
private fun CronScheduleDialog(
    job: CronJob,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember(job.id) { mutableStateOf(job.scheduleExpr ?: job.schedule.orEmpty()) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(Rose.Panel)
                .border(1.dp, Rose.Border, RoundedCornerShape(26.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.menu_cron_edit_schedule_title), style = RoseType.Body.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
            Text(job.name, style = RoseType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Rose.Field)
                    .border(1.dp, Rose.Border, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                if (value.isEmpty()) {
                    Text(stringResource(R.string.menu_cron_edit_schedule_hint), style = RoseType.Label)
                }
                BasicTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    textStyle = RoseType.Body.copy(fontSize = 15.sp),
                    cursorBrush = SolidColor(Rose.Deep),
                    modifier = Modifier.fillMaxWidth(),
                )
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
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (selected) Rose.Bubble else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(font?.label ?: stringResource(R.string.menu_font_default), fontFamily = if (font == null) FontFamily.Default else family, fontSize = 17.sp, color = Rose.Text, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(stringResource(if (font == null) R.string.menu_font_default_preview else R.string.menu_font_sample_preview), fontFamily = if (font == null) FontFamily.Default else family,
                fontSize = 13.sp, color = Rose.Muted, maxLines = 1)
        }
        if (selected) Icon(Icons.Rounded.Check, stringResource(R.string.chat_selected), tint = Rose.Deep, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun PaneHeader(title: String, onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 14.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.menu_back_cd), onClick = onBack)
        Text(title, style = RoseType.Body.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1, modifier = Modifier.padding(start = 4.dp).weight(1f))
        trailing()
    }
}

@Composable
private fun MenuRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, trailing: @Composable () -> Unit = {
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Rose.Muted, modifier = Modifier.size(20.dp))
}, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Rose.Soft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Rose.Deep, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(title, style = RoseType.Body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            Text(detail, style = RoseType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/** The search field every list of the native screens uses. */
@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .background(Rose.Field).border(1.dp, Rose.Border, RoundedCornerShape(24.dp)).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Rose.Muted, modifier = Modifier.size(18.dp))
        Box(Modifier.padding(start = 8.dp).weight(1f)) {
            if (query.isEmpty()) Text(hint, style = RoseType.Label.copy(fontSize = 14.5.sp), maxLines = 1)
            BasicTextField(query, onQuery, singleLine = true, textStyle = RoseType.Body.copy(fontSize = 15.sp),
                cursorBrush = SolidColor(Rose.Deep), modifier = Modifier.fillMaxWidth())
        }
        if (query.isNotEmpty()) Box(
            Modifier.size(48.dp).clip(CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button) { onQuery("") },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, stringResource(R.string.menu_search_clear_cd), tint = Rose.Muted, modifier = Modifier.size(16.dp)) }
    }
}

/** A section's name over its rows, with an optional count beside it. */
@Composable
internal fun SectionTitle(title: String, count: String?, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = RoseType.Label.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Rose.ChipText))
        if (count != null) Text("  $count", style = RoseType.Meta)
    }
}

/** Inline status shown above a non-empty list while refreshing or when a refresh failed (F4). */
@Composable
private fun RefreshStatusBanner(loading: Boolean, failed: Boolean, failureText: String) {
    when {
        loading -> Text(
            stringResource(R.string.menu_refreshing),
            style = RoseType.Label,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        failed -> Text(
            failureText,
            style = RoseType.Label.copy(color = Rose.ChipText),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
}

/** An empty list: the flower, title, optional one-line description, and optional primary action. */
@Composable
internal fun EmptyState(
    text: String,
    description: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxSize().padding(top = 56.dp, start = 28.dp, end = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PixelFlower(28.dp)
        Text(
            text,
            style = if (description != null) RoseType.Body.copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold) else RoseType.Label.copy(fontSize = 14.sp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(top = 14.dp),
        )
        if (!description.isNullOrBlank()) {
            Text(
                description,
                style = RoseType.Label,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            PillButton(actionLabel, filled = true, modifier = Modifier.padding(top = 16.dp), onClick = onAction)
        }
    }
}

@Composable
private fun Toggle(on: Boolean) {
    Box(
        Modifier.size(width = 46.dp, height = 28.dp).clip(RoundedCornerShape(14.dp)).background(if (on) Rose.Deep else Rose.Border).padding(3.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(22.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color.White)) }
}

@Composable
private fun ColumnScope.Loading() {
    Box(Modifier.fillMaxSize().padding(top = 40.dp), contentAlignment = Alignment.TopCenter) { ThinkingIndicator() }
}

@Composable
private fun Note(text: String) {
    Text(text, style = RoseType.Label, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp))
}

/** A line that reports the last action and clears itself. */
@Composable
internal fun Notice(text: String?, onShown: () -> Unit) {
    if (text == null) return
    LaunchedEffect(text) {
        delay(2_500)
        onShown()
    }
    Text(text, fontSize = 13.5.sp, color = Rose.ChipText,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Rose.Soft).padding(horizontal = 14.dp, vertical = 9.dp))
}
