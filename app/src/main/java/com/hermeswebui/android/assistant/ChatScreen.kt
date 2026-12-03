package com.hermeswebui.android.assistant

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import com.hermeswebui.android.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The full-screen chats: the list of earlier chats, and one conversation. It shares every part of a
 * conversation with the quick panel (`AssistantScreen`), in the same rose style.
 */
/** What the chats screen shows besides the conversation state: the list, the bots' pictures and the open tab. */
internal data class ChatsView(
    val chats: List<ChatRow>,
    val loading: Boolean,
    val avatars: Map<String, ImageBitmap>,
    val avatarKey: (String) -> String,
    /** The bot whose chats are listed: [ALL] for every chat, null for the main bot (the server's own profile). */
    val tab: String?,
    val pane: Pane,
    val notice: String? = null,
) {
    companion object {
        /** Every chat of every bot, newest first. */
        const val ALL = "*"
    }
}

internal class ChatsActions(
    val onOpen: (ChatRow) -> Unit,
    val onNew: () -> Unit,
    val onTab: (String?) -> Unit,
    val onDelete: (ChatRow) -> Unit,
    val onRename: (ChatRow, String) -> Unit,
    val onPin: (ChatRow, Boolean) -> Unit,
    val onArchive: (ChatRow) -> Unit,
    val onPoll: () -> Unit,
    val onNoticeShown: () -> Unit,
    val onBackToList: () -> Unit,
    val onRefresh: () -> Unit,
    val onMenu: () -> Unit,
    /** Starts a voice call from the list header. */
    val onVoice: () -> Unit,
    val onExit: () -> Unit,
)

@Composable
internal fun ChatScreen(
    state: AssistantState,
    draft: String,
    mode: AssistantMode,
    photos: List<String>,
    preparing: Int,
    models: ModelChoice,
    actions: AssistantActions,
    view: ChatsView,
    chats: ChatsActions,
    menu: MenuView,
    menuActions: MenuActions,
    room: RoomScreenModel,
) {
    SyncRoseTheme()
    val calm = rememberCalmMotion()
    // The open chat's bot: the profile it belongs to, else the server's own.
    val botRow = state.bot
    val botName = botRow?.title ?: state.profile
    val botAvatar = botName?.let { view.avatars[view.avatarKey(botRow?.name ?: state.profile.orEmpty())] }
    val bot = remember(botName, botAvatar) { botName?.let { Bot(it, botAvatar) } }
    CompositionLocalProvider(
        LocalCalmMotion provides calm, LocalBot provides bot, LocalImageLoader provides actions.loadImage, LocalImageSaver provides actions.saveImage,
        LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = HermesFonts.family),
    ) {
        BackHandler {
            when (view.pane) {
                Pane.LIST -> chats.onExit()
                Pane.CHAT -> chats.onBackToList()
                Pane.ROOM -> room.actions.onBack()
                Pane.MENU -> menuActions.onPane(Pane.LIST)
                else -> menuActions.onPane(Pane.MENU)
            }
        }
        val stateHolder = rememberSaveableStateHolder()
        Box(Modifier.fillMaxSize().background(Rose.Panel)) {
            DotGrid(Modifier.fillMaxWidth().height(180.dp))
            Column(Modifier.fillMaxSize().statusBarsPadding().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
                when (view.pane) {
                    Pane.CHAT -> ChatPane(state, draft, mode, photos, preparing, models, actions, bot, chats.onBackToList, actions.onNewChat)
                    Pane.LIST -> stateHolder.SaveableStateProvider("list") { ListPane(state, actions, view, chats) }
                    Pane.ROOM -> RoomPane(room)
                    else -> MenuPanes(view.pane, menu, menuActions)
                }
            }
        }
    }
}

/** The header's action rail: one hairline capsule, one filled primary, two quiet buttons. */
@Composable
private fun HeaderRail(onVoice: () -> Unit, onNew: () -> Unit, onMenu: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(24.dp)).background(Rose.Field)
            .border(1.dp, Rose.Border, RoundedCornerShape(24.dp)).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        RailAction(Icons.Rounded.Mic, stringResource(R.string.chat_action_voice_start), primary = true, onClick = onVoice)
        RailAction(Icons.Rounded.Add, stringResource(R.string.chat_action_new), onClick = onNew)
        RailAction(Icons.Rounded.Menu, stringResource(R.string.chat_action_menu), onClick = onMenu)
    }
}

@Composable
private fun RailAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String,
                       primary: Boolean = false, onClick: () -> Unit) {
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 900f),
        label = "railPress",
    )
    // The circle is 36dp, the touch target is the platform's 48dp: the rail stays quiet, the thumb
    // still hits it.
    Box(
        Modifier.size(48.dp).clickable(interactionSource = press, indication = null,
            role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(36.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
                .background(if (primary) Rose.Deep else Rose.Field),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (primary) androidx.compose.ui.graphics.Color.White else Rose.Deep,
                modifier = Modifier.size(if (primary) 19.dp else 18.dp))
        }
    }
}

@Composable
private fun ColumnScope.ListPane(state: AssistantState, actions: AssistantActions, view: ChatsView, chats: ChatsActions) {
    var query by rememberSaveable { mutableStateOf("") }
    val connecting = state.link is AssistantLink.Minting || state.link is AssistantLink.Connecting || state.link is AssistantLink.Attaching
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        AssistantAvatar(working = connecting || view.loading, answersDone = 0)
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text("Hermes", style = RoseType.Wordmark, maxLines = 1)
            val (label, color) = linkLabel(state.link)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(color, blinking = connecting)
                Text(label, style = RoseType.Meta, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
            }
        }
        // One toolbar instead of four competing circles: the call is the only filled action, the two
        // that open something sit beside it in the same glass rail. Refresh moved into the menu, where
        // a maintenance action belongs.
        HeaderRail(
            onVoice = chats.onVoice,
            onNew = chats.onNew,
            onMenu = chats.onMenu,
        )
    }
    // General chats and each bot's chats are separate lists. Bots come from the server's roster, or,
    // until it is read, from the profiles the chats themselves name.
    val own = state.profiles.firstOrNull { it.own }?.name
    fun general(row: ChatRow) = if (own != null) row.profile == null || row.profile == own else row.defaultProfile
    val bots = remember(state.profiles, view.chats) {
        state.profiles.filterNot { it.own }.ifEmpty {
            view.chats.filterNot(::general).mapNotNull { it.profile }.distinct().map { ProfileRow(it, it) }
        }
    }
    // One page per tab, in the order of the chips: every chat, the main bot, then each bot. A swipe
    // sideways moves to the next one.
    val tabs = remember(bots) { listOf<String?>(ChatsView.ALL, null) + bots.map { it.name } }
    val pager = rememberPagerState(initialPage = tabs.indexOf(view.tab).coerceAtLeast(0)) { tabs.size }
    val scope = rememberCoroutineScope()
    val chips = rememberLazyListState()
    // A bot's tab can be asked for before the roster names the bot; it is shown once it does.
    LaunchedEffect(tabs) {
        val wanted = tabs.indexOf(view.tab)
        if (wanted >= 0 && wanted != pager.currentPage) pager.scrollToPage(wanted)
    }
    LaunchedEffect(pager, tabs) {
        snapshotFlow { pager.currentPage }.drop(1).collect { page -> if (page in tabs.indices) chats.onTab(tabs[page]) }
    }
    LaunchedEffect(pager.currentPage, bots.size) {
        if (!shouldCollapseBotTabs(bots.size)) {
            chips.animateScrollToItem((pager.currentPage - 1).coerceAtLeast(0))
        }
    }
    // A running chat's row is read again while the list is on screen, so it stops blinking when it ends.
    val anyRunning = view.chats.any { it.running }
    LaunchedEffect(anyRunning) {
        while (anyRunning) {
            delay(6_000)
            chats.onPoll()
        }
    }
    val main = state.profiles.firstOrNull { it.own }?.title
    val collapseBots = shouldCollapseBotTabs(bots.size)
    var showBotSheet by remember { mutableStateOf(false) }
    val activeTab = tabs.getOrNull(pager.currentPage)
    if (collapseBots) {
        val activeBot = activeTab?.takeIf { it != ChatsView.ALL }?.let { name -> bots.firstOrNull { it.name == name } }
        LazyRow(
            state = chips,
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        ) {
            item(key = ChatsView.ALL) {
                TabChip(stringResource(R.string.chat_tab_all), null, activeTab == ChatsView.ALL, picture = false) {
                    scope.launch { pager.animateScrollToPage(0) }
                }
            }
            item(key = "main") {
                TabChip(main?.let { "@$it" } ?: stringResource(R.string.chat_tab_general), view.avatars[view.avatarKey(own ?: "default")], activeTab == null) {
                    scope.launch { pager.animateScrollToPage(1) }
                }
            }
            if (activeBot != null) {
                item(key = "active-${activeBot.name}") {
                    TabChip("@${activeBot.title}", view.avatars[view.avatarKey(activeBot.name)], selected = true) {
                        showBotSheet = true
                    }
                }
            }
            item(key = "bot-picker") {
                TabChip(
                    label = stringResource(R.string.chat_tab_bots_count, bots.size),
                    image = null,
                    selected = false,
                    picture = false,
                    trailingIcon = Icons.Rounded.ExpandMore,
                ) { showBotSheet = true }
            }
        }
    } else {
        LazyRow(
            state = chips,
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        ) {
            items(tabs.size, key = { tabs[it] ?: "" }) { index ->
                val selected = pager.currentPage == index
                val go = { scope.launch { pager.animateScrollToPage(index) }; Unit }
                when (val tab = tabs[index]) {
                    ChatsView.ALL -> TabChip(stringResource(R.string.chat_tab_all), null, selected, picture = false, onClick = go)
                    // The main bot: the server's own profile, by the name its answers carry.
                    null -> TabChip(main?.let { "@$it" } ?: stringResource(R.string.chat_tab_general), view.avatars[view.avatarKey(own ?: "default")], selected, onClick = go)
                    else -> TabChip("@${bots.firstOrNull { it.name == tab }?.title ?: tab}", view.avatars[view.avatarKey(tab)], selected, onClick = go)
                }
            }
        }
    }
    if (showBotSheet && collapseBots) {
        BotPickerSheet(
            bots = bots,
            chats = view.chats,
            selectedBot = activeTab?.takeIf { it != ChatsView.ALL },
            avatar = { name -> view.avatars[view.avatarKey(name)] },
            onDismiss = { showBotSheet = false },
            onSelect = { name ->
                showBotSheet = false
                val target = tabs.indexOf(name)
                if (target >= 0) scope.launch { pager.animateScrollToPage(target) }
            },
        )
    }
    SearchField(query, { query = it }, stringResource(R.string.chat_search_hint), Modifier.padding(horizontal = 20.dp).padding(top = 12.dp))
    Box(Modifier.padding(horizontal = 20.dp).padding(top = 10.dp)) { Banner(state.link, actions) }
    Notice(view.notice, chats.onNoticeShown)

    var acting by remember { mutableStateOf<ChatRow?>(null) }
    var renaming by remember { mutableStateOf<ChatRow?>(null) }
    var deleting by remember { mutableStateOf<ChatRow?>(null) }
    acting?.let { row ->
        ChatSheet(
            row,
            onDismiss = { acting = null },
            onRename = { acting = null; renaming = row },
            onPin = { acting = null; chats.onPin(row, !row.pinned) },
            onArchive = { acting = null; chats.onArchive(row) },
            onDelete = { acting = null; deleting = row },
        )
    }
    renaming?.let { row ->
        RenameDialog(row.title.orEmpty(), onDismiss = { renaming = null }) { title ->
            renaming = null
            chats.onRename(row, title)
        }
    }
    deleting?.let { row ->
        ConfirmDialog(
            title = stringResource(R.string.chat_delete_title),
            body = stringResource(R.string.chat_delete_body, row.title ?: stringResource(R.string.chat_untitled)),
            confirm = stringResource(R.string.chat_delete_confirm),
            onDismiss = { deleting = null },
        ) {
            deleting = null
            chats.onDelete(row)
        }
    }
    val listStateHolder = rememberSaveableStateHolder()
    val needle = query.trim()
    HorizontalPager(pager, modifier = Modifier.weight(1f).fillMaxWidth(), key = { tabs.getOrNull(it) ?: "" }) { page ->
        val tab = tabs.getOrNull(page)
        listStateHolder.SaveableStateProvider("tab-${tab ?: "main"}") {
            ChatList(tab, state.profiles, view, own, needle, onAct = { acting = it }, onOpen = chats.onOpen, onNew = chats.onNew)
        }
    }
}

internal fun chatSections(rows: List<ChatRow>, tab: String?, strings: StringResolver): List<Pair<String, List<ChatRow>>> {
    val all = if (tab == ChatsView.ALL) listOf(strings.get(R.string.chat_tab_all) to rows.sortedByDescending { it.lastActiveAt ?: 0.0 }) else {
        val messaging = rows.filter { it.kind == ChatKind.MESSAGING }.groupBy { it.source ?: "messaging" }
        listOf(
            strings.get(R.string.chat_section_bot) to rows.filter { it.kind == ChatKind.BOT },
            strings.get(R.string.chat_section_room) to rows.filter { it.kind == ChatKind.ROOM },
            strings.get(R.string.chat_section_app) to rows.filter { it.kind == ChatKind.CHAT }.sortedByDescending { it.pinned },
        ) +
            messaging.map { (source, threads) -> platformLabel(source, strings) to threads } +
            listOf(strings.get(R.string.chat_section_cron) to rows.filter { it.kind == ChatKind.CRON })
    }
    return all.filter { it.second.isNotEmpty() }
}

/** One tab's chats. [tab] is [ChatsView.ALL], null for the main bot, or a bot's profile name. */
@Composable
private fun ChatList(
    tab: String?,
    profiles: List<ProfileRow>,
    view: ChatsView,
    own: String?,
    needle: String,
    onAct: (ChatRow) -> Unit,
    onOpen: (ChatRow) -> Unit,
    onNew: () -> Unit,
) {
    val rows = remember(view.chats, tab, own, needle, profiles) {
        fun general(row: ChatRow) = if (own != null) row.profile == null || row.profile == own else row.defaultProfile
        // A bot's standing chat is not among the recent chats: it heads its bot's tab and joins the full list.
        val standing = when (tab) {
            ChatsView.ALL -> profiles.mapNotNull { it.chat }
            else -> listOfNotNull(profiles.firstOrNull { if (tab == null) it.own else it.name == tab }?.chat)
        }
        (standing + view.chats
            .filter { tab == ChatsView.ALL || (if (tab == null) general(it) else it.profile == tab) }
            .filter { it.kind != ChatKind.ROOM || tab == ChatsView.ALL || tab == null }
            .filter { row -> standing.none { it.id == row.id && it.profile == row.profile } })
            .filter { needle.isEmpty() || it.title.orEmpty().contains(needle, true) || it.preview.orEmpty().contains(needle, true) }
    }
    val strings = rememberStringResolver()
    // Bot chat, app chats, each messaging platform and cron runs are separate sections, in that order.
    val sections = remember(rows, tab, strings) { chatSections(rows, tab, strings) }
    when {
        rows.isEmpty() && view.loading -> Box(Modifier.fillMaxSize().padding(top = 40.dp), contentAlignment = Alignment.TopCenter) { ThinkingIndicator() }
        rows.isEmpty() && needle.isEmpty() -> EmptyState(
            text = stringResource(R.string.chat_empty_title),
            description = stringResource(R.string.chat_empty_description),
            actionLabel = stringResource(R.string.chat_action_new),
            onAction = onNew,
        )
        rows.isEmpty() -> EmptyState(stringResource(R.string.chat_search_empty))
        else -> {
            val listState = rememberLazyListState()
            LazyColumn(state = listState, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
                sections.forEach { (title, chatRows) ->
                    item(key = "section-$title", contentType = "section") { SectionTitle(title, "${chatRows.size}", Modifier.padding(start = 10.dp, top = 14.dp, bottom = 2.dp)) }
                    items(chatRows, key = { "${it.kind}/${it.profile}/${it.id}" }, contentType = { "chat" }) { row ->
                        ChatRowItem(
                            row, view.avatars[view.avatarKey(row.profile ?: own ?: "default")],
                            tag = kindTag(row, strings).takeIf { tab == ChatsView.ALL },
                            // A bot's standing chat is the bot itself; it is not renamed or removed from here.
                            onLongClick = { onAct(row) }.takeIf { row.kind != ChatKind.BOT && row.kind != ChatKind.ROOM },
                        ) { onOpen(row) }
                    }
                }
            }
        }
    }
}

/** What a long press on a chat offers. */
@Composable
private fun ChatSheet(row: ChatRow, onDismiss: () -> Unit, onRename: () -> Unit, onPin: () -> Unit, onArchive: () -> Unit, onDelete: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Rose.Panel).border(1.dp, Rose.Border, RoundedCornerShape(26.dp)).padding(vertical = 10.dp)) {
            Text(row.title ?: stringResource(R.string.chat_untitled), style = RoseType.Body.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 22.dp).padding(top = 10.dp, bottom = 8.dp))
            SheetRow(Icons.Rounded.Edit, stringResource(R.string.chat_sheet_rename), onClick = onRename)
            SheetRow(Icons.Rounded.PushPin, stringResource(if (row.pinned) R.string.chat_sheet_unpin else R.string.chat_sheet_pin), onClick = onPin)
            SheetRow(Icons.Rounded.Archive, stringResource(R.string.chat_sheet_archive), stringResource(R.string.chat_sheet_archive_detail), onClick = onArchive)
            SheetRow(Icons.Rounded.DeleteOutline, stringResource(R.string.chat_sheet_delete), strong = true, onClick = onDelete)
        }
    }
}

@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, detail: String? = null, strong: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 22.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (strong) Rose.Deep else Rose.Muted, modifier = Modifier.size(20.dp))
        Column(Modifier.padding(start = 14.dp)) {
            Text(label, style = RoseType.Body.copy(fontSize = 15.5.sp, color = if (strong) Rose.Deep else Rose.Text, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal))
            if (detail != null) Text(detail, style = RoseType.Label.copy(fontSize = 12.sp))
        }
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var title by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(current, androidx.compose.ui.text.TextRange(0, current.length))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val ready = title.text.isNotBlank() && title.text.trim() != current
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Rose.Panel).border(1.dp, Rose.Border, RoundedCornerShape(26.dp)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(R.string.chat_sheet_rename), style = RoseType.Body.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
            BasicTextField(
                title, { title = it.copy(text = it.text.take(120)) }, singleLine = true, textStyle = RoseType.Body.copy(fontSize = 15.5.sp),
                cursorBrush = SolidColor(Rose.Deep),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).clip(RoundedCornerShape(16.dp)).background(Rose.Field)
                    .border(1.dp, Rose.Rose, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(R.string.chat_action_cancel), filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                PillButton(stringResource(R.string.chat_rename_confirm), filled = true, modifier = Modifier.weight(1f).alpha(if (ready) 1f else 0.45f)) { if (ready) onRename(title.text.trim()) }
            }
        }
    }
}

/** What kind of chat a row of the full list is; an ordinary chat needs no tag. */
internal fun kindTag(row: ChatRow, strings: StringResolver): String? = when (row.kind) {
    ChatKind.BOT -> strings.get(R.string.chat_tag_bot)
    ChatKind.MESSAGING -> platformLabel(row.source ?: "messaging", strings)
    ChatKind.CRON -> strings.get(R.string.chat_tag_cron)
    ChatKind.ROOM -> strings.get(R.string.chat_tag_room)
    ChatKind.CHAT -> null
}

/** A messaging source as its section title. */
private fun platformLabel(source: String, strings: StringResolver): String = when (source) {
    "telegram" -> strings.get(R.string.chat_platform_telegram)
    "discord" -> strings.get(R.string.chat_platform_discord)
    "slack" -> strings.get(R.string.chat_platform_slack)
    "whatsapp" -> strings.get(R.string.chat_platform_whatsapp)
    "email" -> strings.get(R.string.chat_platform_email)
    "sms" -> strings.get(R.string.chat_platform_sms)
    else -> source.replaceFirstChar { it.uppercase() }
}

internal const val BOT_SHEET_THRESHOLD = 5
internal const val BOT_SHEET_SEARCH_THRESHOLD = 8

internal fun shouldCollapseBotTabs(botCount: Int): Boolean = botCount >= BOT_SHEET_THRESHOLD

internal fun shouldShowBotSheetSearch(botCount: Int): Boolean = botCount >= BOT_SHEET_SEARCH_THRESHOLD

internal fun botChatCount(bot: ProfileRow, chats: List<ChatRow>): Int {
    val matching = chats.filter { it.profile == bot.name }
    val standing = bot.chat?.takeIf { s -> matching.none { it.id == s.id && it.profile == s.profile } }
    return matching.size + if (standing != null) 1 else 0
}

internal fun sortBotsByRecentActivity(bots: List<ProfileRow>, chats: List<ChatRow>): List<ProfileRow> {
    val latestByBot = bots.associate { bot ->
        val matching = chats.filter { it.profile == bot.name }
        val standing = bot.chat?.takeIf { s -> matching.none { it.id == s.id && it.profile == s.profile } }
        val latest = (listOfNotNull(standing) + matching).mapNotNull { it.lastActiveAt }.maxOrNull()
        bot.name to latest
    }
    return bots.withIndex().sortedWith(
        compareByDescending<IndexedValue<ProfileRow>> { latestByBot[it.value.name] != null }
            .thenByDescending { latestByBot[it.value.name] ?: Double.NEGATIVE_INFINITY }
            .thenBy { it.index },
    ).map { it.value }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BotPickerSheet(
    bots: List<ProfileRow>,
    chats: List<ChatRow>,
    selectedBot: String?,
    avatar: (String) -> ImageBitmap?,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val sorted = remember(bots, chats) { sortBotsByRecentActivity(bots, chats) }
    val filtered = remember(sorted, query) {
        val needle = query.trim()
        if (needle.isEmpty()) sorted else sorted.filter { it.title.contains(needle, ignoreCase = true) || it.name.contains(needle, ignoreCase = true) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        containerColor = Rose.Panel,
        scrimColor = Rose.Scrim,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.chat_bot_sheet_title),
                style = RoseType.Body.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(bottom = 12.dp),
            )
            if (shouldShowBotSheetSearch(bots.size)) {
                SearchField(query, { query = it }, stringResource(R.string.chat_bot_search_hint), Modifier.padding(bottom = 12.dp))
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(filtered, key = { it.name }) { bot ->
                    val selected = bot.name == selectedBot
                    val count = remember(bot, chats) { botChatCount(bot, chats) }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) Rose.Bubble else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable(role = Role.Button) { onSelect(bot.name) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BotAvatar(avatar(bot.name), 40.dp)
                        Text(
                            "@${bot.title}",
                            style = RoseType.Body.copy(fontSize = 15.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 12.dp).weight(1f),
                        )
                        Text("$count", style = RoseType.Meta, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                        if (selected) {
                            Icon(Icons.Rounded.Check, stringResource(R.string.chat_selected), tint = Rose.Deep, modifier = Modifier.padding(start = 8.dp).size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabChip(
    label: String,
    image: ImageBitmap?,
    selected: Boolean,
    picture: Boolean = true,
    trailingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(if (selected) Rose.Bubble else Rose.Field)
            .border(1.dp, if (selected) Rose.Rose else Rose.Border, RoundedCornerShape(25.dp))
            .clickable(role = Role.Tab, onClick = onClick).padding(start = if (picture) 5.dp else 16.dp, end = if (picture || trailingIcon != null) 14.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (picture) BotAvatar(image, 40.dp)
        Text(label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Rose.ChipText else Rose.Text, maxLines = 1, modifier = Modifier.padding(start = if (picture) 7.dp else 0.dp))
        if (trailingIcon != null) {
            Icon(trailingIcon, null, tint = if (selected) Rose.ChipText else Rose.Muted, modifier = Modifier.padding(start = 4.dp).size(16.dp))
        }
    }
}

@Composable
private fun ChatRowItem(row: ChatRow, image: ImageBitmap?, tag: String?, onLongClick: (() -> Unit)?, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = if (onLongClick != null) stringResource(R.string.chat_row_long_click_label) else null,
                onLongClick = onLongClick?.let { act -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); act() } },
            )
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The owning bot's picture; the Hermes icon when it has none.
        BotAvatar(image, 46.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.pinned && row.kind != ChatKind.BOT) Icon(Icons.Rounded.PushPin, stringResource(R.string.chat_pinned_cd), tint = Rose.Rose, modifier = Modifier.padding(end = 5.dp).size(14.dp))
                Text(row.title ?: stringResource(R.string.chat_untitled), style = RoseType.Body.copy(fontSize = 15.5.sp, fontWeight = if (row.unread) FontWeight.Bold else FontWeight.Medium),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (tag != null) Text(tag, style = RoseType.Meta.copy(color = Rose.ChipText), maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(8.dp)).background(Rose.Soft).padding(horizontal = 6.dp, vertical = 2.dp))
                // The dot blinks while an answer is being written, and until an answer that came is read.
                if (row.running || row.unread) Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(if (row.running) Rose.Deep else Rose.Rose, blinking = true)
                }
            }
            row.preview?.let { Text(it, style = RoseType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
        }
        val strings = rememberStringResolver()
        row.lastActiveAt?.let { Text(ago(it, strings), style = RoseType.Meta, maxLines = 1, modifier = Modifier.padding(start = 10.dp)) }
    }
}

@Composable
private fun ColumnScope.ChatPane(
    state: AssistantState,
    draft: String,
    mode: AssistantMode,
    photos: List<String>,
    preparing: Int,
    models: ModelChoice,
    actions: AssistantActions,
    bot: Bot?,
    onBack: () -> Unit,
    onNew: () -> Unit,
) {
    val turn = state.activeTurn
    val connecting = state.link is AssistantLink.Minting || state.link is AssistantLink.Connecting || state.link is AssistantLink.Attaching
    val fresh = state.storedId == null && state.turns.isEmpty()
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 14.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.chat_list_cd), onClick = onBack)
        if (bot != null) BotAvatar(bot.image, 42.dp, Modifier.padding(start = 2.dp))
        Column(Modifier.padding(start = if (bot != null) 9.dp else 4.dp).weight(1f)) {
            Text(state.title ?: stringResource(if (fresh) R.string.chat_action_new else R.string.chat_title_default), style = RoseType.Body.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (label, color) = if (turn != null) "WRITING" to Rose.Deep else linkLabel(state.link)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(color, blinking = turn != null || connecting)
                Text(label, style = RoseType.Meta, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                if (turn != null) Elapsed(turn.id)
            }
        }
        if (fresh) ModelChip(models, actions)
        else RoundIcon(Icons.Rounded.Add, stringResource(R.string.chat_action_new), filled = true, onClick = onNew)
    }
    Box(Modifier.weight(1f).padding(horizontal = 20.dp)) {
        when {
            state.history.isNotEmpty() || state.turns.isNotEmpty() || state.requests.isNotEmpty() -> Conversation(state, replaceable = false, actions = actions)
            state.opening -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ThinkingIndicator() }
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.chat_greeting_eyebrow), style = RoseType.Label)
                    BeatingHeart(Modifier.padding(start = 6.dp))
                }
                Text(stringResource(R.string.chat_greeting_prompt), style = RoseType.Greeting, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(80.dp))
            }
        }
    }
    Footer(state, draft, mode, photos, preparing, conversation = true, actions = actions)
}

private val SHORT_DATE_FORMATS = ThreadLocal.withInitial { mutableMapOf<String, SimpleDateFormat>() }

/** How long ago [seconds] (Unix time) was, in the short form a list row has room for. */
internal fun ago(seconds: Double, strings: StringResolver, now: Long = System.currentTimeMillis()): String {
    val minutes = (now / 1_000 - seconds.toLong()) / 60
    return when {
        minutes < 1 -> strings.get(R.string.chat_time_just_now)
        minutes < 60 -> strings.get(R.string.chat_time_minutes_ago, minutes)
        minutes < 24 * 60 -> strings.get(R.string.chat_time_hours_ago, minutes / 60)
        minutes < 7 * 24 * 60 -> strings.get(R.string.chat_time_days_ago, minutes / (24 * 60))
        else -> {
            val pattern = strings.get(R.string.chat_time_short_date)
            val format = SHORT_DATE_FORMATS.get()!!.getOrPut(pattern) { SimpleDateFormat(pattern, Locale.KOREA) }
            format.format(Date(seconds.toLong() * 1_000))
        }
    }
}
