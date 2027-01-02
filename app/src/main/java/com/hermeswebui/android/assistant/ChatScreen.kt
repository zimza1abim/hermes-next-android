package com.hermeswebui.android.assistant

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.hermeswebui.android.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The full-screen chats: the list of earlier chats, and one conversation. It shares every part of a
 * conversation with the quick panel (`AssistantScreen`), in the same style.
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
    /** The order the user gave the bots, see [ListPrefs.botOrder]. */
    val botOrder: List<String> = emptyList(),
    /** The bots a new group can have; empty when the server cannot run one. */
    val groupable: List<ProfileRow> = emptyList(),
    /** Whether the open conversation's edge stays in sight beside the list; going home puts it away. */
    val peek: Boolean = true,
    /** The chats that stand still until they are answered. */
    val waiting: List<WaitingChat> = emptyList(),
    /** What the server found for the words in the search field. */
    val found: ChatsFound = ChatsFound(),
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
    /** Brings back the conversation whose edge shows beside the list. */
    val onResume: () -> Unit,
    val onRefresh: () -> Unit,
    /** Starts a voice call from the list header. */
    val onVoice: () -> Unit,
    val onExit: () -> Unit,
    /** The bots as the user arranged them; null is the main bot. */
    val onBotOrder: (List<String?>) -> Unit = {},
    /** Makes a group chat with this name and these bots. */
    val onNewGroup: (String, List<ProfileRow>) -> Unit = { _, _ -> },
    /** The whole list, without the edge of a conversation beside it. */
    val onHome: () -> Unit = {},
    val onWaiting: (WaitingChat) -> Unit = {},
    /** Looks which chats wait; asked for again and again while the list is on screen. */
    val onLookWaiting: () -> Unit = {},
    /** A new chat with this bot, or a call to it; null is the main bot. */
    val onNewWith: (String?) -> Unit = {},
    val onCall: (String?) -> Unit = {},
    /** Looks for these words in all chats of the bot of this tab; fewer than [ChatSearch.LEAST] letters end a search. */
    val onFind: (String, String?) -> Unit = { _, _ -> },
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
    botView: BotView = BotView(),
    botActions: BotActions = BotActions(),
    work: WorkPages = WorkPages(),
    routines: RoutineActions = RoutineActions(),
    reading: ReadLaterView = ReadLaterView(),
    readingActions: ReadLaterActions = ReadLaterActions(),
    limits: Map<String, BotLimits> = emptyMap(),
    discover: DiscoverView = DiscoverView(),
    discoverActions: DiscoverActions = DiscoverActions(),
    /** Which half of discover is open: what is to be read, or what is looked into. */
    later: Boolean = false,
    onLater: (Boolean) -> Unit = {},
) = ChatTheme {
    val calm = rememberCalmMotion()
    // The open chat's bot: the profile it belongs to, else the server's own.
    val context = LocalContext.current
    // Before the server named its bots, they are the ones this phone last saw.
    val botRow = state.bot ?: remember(state.profile) { BotDirectory.known(context).firstOrNull { if (state.profile == null) it.own else it.name == state.profile } }
    val botName = botRow?.title ?: state.profile
    val botAvatar = botName?.let { view.avatars[view.avatarKey(botRow?.name ?: state.profile.orEmpty())] }
    // The main bot's face is the plain one; every other bot's comes from its name.
    val botSeed = if (botRow != null) botRow.name.takeUnless { botRow.own } else state.profile
    val bot = remember(botName, botAvatar, botSeed) { botName?.let { Bot(it, botAvatar, botSeed) } }
    // One bot can name another in a chat of its own; it shows as the bot everybody knows.
    val mentions = remember(state.profiles, view.avatars) {
        state.profiles.takeIf { it.isNotEmpty() }?.let { MentionBook(RoomRoster.ofServer(it)) { name -> view.avatars[view.avatarKey(name)] } }
    }
    // The same functions from word to word and from key to key: a new one would draw every message again.
    val latestActions by rememberUpdatedState(botActions)
    val botPage = botRow?.name ?: state.profile
    val openBotPage: () -> Unit = remember(botPage) { { latestActions.onOpen(botPage) } }
    val avatarOf: (String) -> ImageBitmap? = remember(view.avatars) { { name -> view.avatars[view.avatarKey(name)] } }
    CompositionLocalProvider(
        LocalCalmMotion provides calm, LocalMentions provides mentions, LocalBot provides bot, LocalBotPage provides openBotPage, LocalImageLoader provides actions.loadImage, LocalImageSaver provides actions.saveImage, LocalFileSaver provides actions.saveFile, LocalBotFiles provides actions.botFiles,
    ) {
        // The menu is opened from any page with the dock, and back leads there again.
        var menuFrom by rememberSaveable { mutableStateOf(Pane.LIST) }
        val goBack = {
            when (view.pane) {
                Pane.LIST -> chats.onExit()
                Pane.CHAT -> chats.onBackToList()
                Pane.ROOM -> room.actions.onBack()
                Pane.MENU -> menuActions.onPane(menuFrom)
                Pane.BOT -> botActions.onLeave()
                else -> menuActions.onPane(view.pane.parent)
            }
        }
        BackHandler(onBack = goBack)
        val stateHolder = rememberSaveableStateHolder()
        // The menu and its pages lie over the chats, which stay as they were underneath.
        val menuPane = view.pane.takeUnless { it == Pane.LIST || it == Pane.CHAT || it == Pane.ROOM }
        var under by remember { mutableStateOf(if (menuPane == null) view.pane else Pane.LIST) }
        if (menuPane == null) under = view.pane
        val listed = under == Pane.LIST
        val listSeen = listed && menuPane == null
        // A covered list does not follow every word of the answer being written over it.
        val listState = kept(state, listSeen)
        val listView = kept(view, listSeen)
        // Put away, a conversation is only opened again from the list.
        val chatOpen = (state.storedId != null || state.turns.isNotEmpty()) && (view.peek || !listed)
        // What was on the card keeps being drawn while the card slides away, also a group that is closed by then.
        var group by remember { mutableStateOf(under == Pane.ROOM) }
        if (!listed) group = under == Pane.ROOM
        // Once the card stands aside, the conversation it can bring back takes the place of a group that was left.
        LaunchedEffect(listed, chatOpen) {
            if (!listed || !chatOpen || !group) return@LaunchedEffect
            if (!calm) delay(Motion.GLIDE_MS)
            group = false
        }
        var lastRoom by remember { mutableStateOf(room) }
        if (under == Pane.ROOM) lastRoom = room
        val dock = DockModel(
            news = setOfNotNull(DockTab.CHATS.takeIf { view.waiting.isNotEmpty() || view.chats.any { it.unread } }, DockTab.DISCOVER.takeIf { discover.items.any { !it.seen } }, DockTab.ROUTINES.takeIf { menu.results.any { it.unread } }),
            onTab = { menuActions.onPane(it.pane) }, onVoice = chats.onVoice,
            onMenu = {
                menuFrom = view.pane.takeIf { it.docked } ?: Pane.LIST
                menuActions.onPane(Pane.MENU)
            },
        )
        // A page over the chats pushes them back a little, so the two do not look like one flat strip.
        val pushed by animateFloatAsState(if (menuPane != null && !menuPane.docked) 1f else 0f, if (calm) snap() else Motion.glide(), 0.001f, label = "pushed")
        val dim = Ink.Backdrop
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = -pushed * size.width * Motion.ASIDE }.drawWithContent {
            if (pushed >= 1f) return@drawWithContent
            drawContent()
            if (pushed > 0f) drawRect(dim.copy(alpha = pushed * (1f - Motion.DIMMED)))
        }) { ChatDeck(
            open = listed,
            resumable = chatOpen,
            resumeLabel = stringResource(R.string.chat_resume_cd, state.title ?: bot?.name ?: stringResource(R.string.chat_title_default)),
            onOpen = { if (group) room.actions.onBack() else chats.onBackToList() },
            onResume = chats.onResume,
            onAway = chats.onHome,
            covered = menuPane != null,
            list = {
                stateHolder.SaveableStateProvider("list") {
                    ListPane(listState, actions, listView, chats, listSeen, openId = (state.openedId ?: state.storedId).takeIf { chatOpen }, onBot = botActions.onOpen, onRefresh = menuActions.onRefreshChats, dock = dock)
                }
            },
            card = {
                if (group) RoomPane(
                    lastRoom, state.profiles, avatar = avatarOf,
                    pinned = view.chats.any { it.kind == ChatKind.ROOM && it.pinned && it.id == lastRoom.state.open?.room?.id },
                    onPin = { pinned -> view.chats.firstOrNull { it.kind == ChatKind.ROOM && it.id == lastRoom.state.open?.room?.id }?.let { chats.onPin(it, pinned) } },
                )
                else ChatPane(state, draft, mode, photos, preparing, models, actions, limits[state.profile ?: botRow?.name], inSight = !listed && menuPane == null, bot, chats.onBackToList, actions.onNewChat)
            },
        ) }
        MenuLayer(menuPane, onBack = goBack) { page ->
            when (page) {
                Pane.MENU -> LeafPage { MenuPanes(page, menu, menuActions, link = state.link, onLeave = goBack) }
                Pane.READ -> {
                    val people = RoutinePeople(state.profiles, avatarOf)
                    val halves = @Composable { DiscoverHalves(later, onLater) }
                    if (later) ReadLaterPage(reading, readingActions, people, halves) { DockPage(DockTab.DISCOVER, dock, it) }
                    else DiscoverPage(discover, discoverActions, people, halves) { DockPage(DockTab.DISCOVER, dock, it) }
                }
                Pane.CRON -> RoutinesPage(menu, menuActions, routines, RoutinePeople(state.profiles, avatarOf), only = null, home = { DockPage(DockTab.ROUTINES, dock, it) }, onBack = null)
                Pane.BOT_CRON -> RoutinesPage(menu, menuActions, routines, RoutinePeople(state.profiles, avatarOf), only = botView.profile, home = { LeafPage(it) }, onBack = goBack)
                else -> Column(Modifier.fillMaxSize().background(Ink.Canvas).statusBarsPadding().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
                    MenuPanes(page, menu, menuActions, BotPageModel(botView, state.profiles, avatarOf, limits[botView.profile]), botActions, work)
                }
            }
        }
    }
}

/**
 * The pages over the chats. A page of the dock takes the place of the one before; any other comes in from the right
 * over it, and goes back the same way.
 */
@Composable
private fun MenuLayer(pane: Pane?, onBack: () -> Unit, page: @Composable (Pane) -> Unit) {
    val calm = LocalCalmMotion.current
    var back by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val latestOnBack by rememberUpdatedState(onBack)
    // A page that asks something first (unsaved words, an open card) takes the gesture before this does.
    PredictiveBackHandler(enabled = pane != null) { events ->
        fun letGo() = scope.launch { if (calm) back = 0f else animate(back, 0f, animationSpec = Motion.glide()) { value, _ -> back = value } }
        try {
            events.collect { if (!calm) back = it.progress }
            latestOnBack()
            letGo()
        } catch (cancelled: CancellationException) {
            letGo()
            throw cancelled
        }
    }
    val shown = kept(pane ?: Pane.MENU, pane != null)
    val glide = Motion.glide(IntOffset.VisibilityThreshold)
    AnimatedVisibility(
        visible = pane != null,
        enter = if (calm) EnterTransition.None else if (shown.docked) fadeIn(Motion.quick()) else slideInHorizontally(glide) { it },
        exit = if (calm) ExitTransition.None else if (shown.docked) fadeOut(Motion.quick()) else slideOutHorizontally(glide) { it },
        modifier = Modifier.graphicsLayer {
            if (back <= 0f) return@graphicsLayer
            transformOrigin = TransformOrigin(1f, 0.5f)
            scaleX = 1f - 0.07f * back
            scaleY = scaleX
            clip = true
            shape = RoundedCornerShape(34.dp.toPx() * back)
        },
    ) {
        AnimatedContent(
            shown,
            transitionSpec = { if (initialState.docked && targetState.docked) Motion.swap(calm) else Motion.page(deeper = targetState.depth >= initialState.depth, calm) },
            label = "menu",
        ) { page(it) }
    }
}

/** A dot over the corner of a picture, cut out from it by a ring in the canvas's colour. */
@Composable
private fun BadgeDot(color: Color, modifier: Modifier = Modifier, blinking: Boolean = false, size: androidx.compose.ui.unit.Dp = 13.dp) {
    Box(modifier.clip(CircleShape).background(Ink.Backdrop).padding(3.dp)) { StatusDot(color, blinking, size) }
}

/** The drawer: every chat, by bot. [active] is false while the list only shows from under a sliding conversation. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListPane(
    state: AssistantState, actions: AssistantActions, view: ChatsView, chats: ChatsActions,
    active: Boolean, openId: String?, onBot: (String?) -> Unit, onRefresh: () -> Unit, dock: DockModel,
) = Box(Modifier.fillMaxSize().background(Ink.Backdrop)) {
    val backdrop = rememberBackdrop()
    // Counts the ways home; each one brings the whole list to its top.
    var home by remember { mutableIntStateOf(0) }
    val goHome = { home++; chats.onHome() }
    val calm = LocalCalmMotion.current
    Column(Modifier.fillMaxSize().backdropSource(backdrop).background(Ink.Backdrop).statusBarsPadding().imePadding()) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var newGroup by remember { mutableStateOf(false) }
    if (newGroup) NewGroupSheet(view.groupable, { view.avatars[view.avatarKey(it)] }, onDismiss = { newGroup = false }) { name, picked ->
        newGroup = false
        chats.onNewGroup(name, picked)
    }
    val closeSearch = {
        searching = false
        query = ""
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
    // One page per tab, in the order of the strip: every chat, then the bots as the user arranged them,
    // null being the main bot. A swipe sideways moves to the next one.
    val order = remember(bots, view.botOrder) { orderedBots(listOf<String?>(null) + bots.map { it.name }, view.botOrder) }
    val tabs = remember(order) { listOf<String?>(ChatsView.ALL) + order }
    AnimatedContent(searching, transitionSpec = { Motion.swap(calm) }, label = "search") { asks -> if (asks) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, { query = it }, stringResource(R.string.chat_search_hint), Modifier.weight(1f), focused = true)
            Box(
                Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = closeSearch).padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.chat_action_cancel), style = InkType.Row.copy(fontSize = 15.sp)) }
        }
    } else {
        // As high as the titles of the dock's other pages, so the menu stays where it is from one to the next.
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 10.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            AppMark(goHome, Modifier.weight(1f).padding(end = 8.dp))
            HeadActions(dock.onMenu, Modifier.trailing()) {
                HeadAction(Icons.Rounded.Search, stringResource(R.string.chat_action_search)) { searching = true }
                // With one bot alone there is nothing to choose.
                if (bots.isEmpty()) HeadAction(Icons.Rounded.Add, stringResource(R.string.chat_action_new), chats.onNew) else Box {
                    var adding by remember { mutableStateOf(false) }
                    HeadAction(Icons.Rounded.Add, stringResource(R.string.chat_action_add)) { adding = true }
                    InkMenu(adding, onDismiss = { adding = false }) {
                        InkMenuRow(Icons.Rounded.ChatBubbleOutline, stringResource(R.string.chat_action_new)) { adding = false; chats.onNew() }
                        InkMenuRow(Icons.Rounded.Group, stringResource(R.string.chat_new_group_short)) { adding = false; newGroup = true }
                    }
                }
            }
        }
    } }
    val pager = rememberPagerState(initialPage = tabs.indexOf(view.tab).coerceAtLeast(0)) { tabs.size }
    val scope = rememberCoroutineScope()
    // A bot's tab can be asked for before the roster names the bot; it is shown once it does.
    LaunchedEffect(tabs) {
        val wanted = tabs.indexOf(view.tab)
        if (wanted >= 0 && wanted != pager.currentPage) pager.scrollToPage(wanted)
    }
    LaunchedEffect(pager, tabs) {
        // Where it is going, not what it passes: a way across three bots does not light up each of them.
        snapshotFlow { pager.targetPage }.drop(1).collect { page -> if (page in tabs.indices) chats.onTab(tabs[page]) }
    }
    // A running chat's row is read again while the list is on screen, so it stops blinking when it ends.
    val anyRunning = view.chats.any { it.running }
    WhileShown(anyRunning, active) {
        while (anyRunning && active) {
            delay(6_000)
            chats.onPoll()
        }
    }
    // A bot that asks something does so while it is at work, so then it is looked for more often.
    val anybody = state.profiles.isNotEmpty()
    WhileShown(anyRunning || view.waiting.isNotEmpty(), anybody, active) {
        while (active && anybody) {
            chats.onLookWaiting()
            delay(if (anyRunning || view.waiting.isNotEmpty()) 4_000 else 12_000)
        }
    }
    val activeTab = tabs.getOrNull(pager.targetPage)
    val showAll: () -> Unit = { scope.launch { pager.glideTo(0, calm) } }
    val wholeList = rememberLazyListState()
    LaunchedEffect(home) {
        if (home == 0) return@LaunchedEffect
        closeSearch()
        // One movement at a time: from a bot's chats the whole list comes in already at its top.
        if (pager.targetPage == 0) wholeList.glideToStart(calm) else {
            wholeList.requestScrollToItem(0)
            pager.glideTo(0, calm)
        }
    }
    // Back undoes one step at a time: the search, then the bot whose chats are shown, then the screen.
    BackHandler(enabled = active && (searching || activeTab != ChatsView.ALL)) { if (searching) closeSearch() else showAll() }
    val mainTitle = state.profiles.firstOrNull { it.own }?.title ?: stringResource(R.string.chat_tab_general)
    AnimatedVisibility(visible = !searching, enter = Motion.unfold(calm), exit = Motion.fold(calm)) {
        BotStrip(
            bots = remember(order, bots, view.chats, view.avatars, mainTitle, own) {
                val chatsOf = view.chats.groupBy { it.profile }
                order.mapNotNull { name ->
                    if (name == null) StripBot(null, mainTitle, view.avatars[view.avatarKey(own ?: "default")], botPulse(view.chats.filter { general(it) && it.kind != ChatKind.ROOM }))
                    else bots.firstOrNull { it.name == name }?.let { bot ->
                        StripBot(name, bot.title, view.avatars[view.avatarKey(name)], botPulse(chatsOf[name].orEmpty() + listOfNotNull(bot.chat)))
                    }
                }
            },
            activeTab = activeTab,
            onArrange = chats.onBotOrder,
            onSettings = onBot,
            onNewWith = chats.onNewWith,
            onCall = chats.onCall,
            // A second tap on the picked bot goes back to every chat.
            onPick = { tab -> if (tab == activeTab) showAll() else tabs.indexOf(tab).takeIf { it >= 0 }?.let { scope.launch { pager.glideTo(it, calm) } } },
        )
    }
    Box(Modifier.padding(horizontal = 14.dp).padding(top = 8.dp)) { Banner(state.link, actions, ground = Ink.Raised) }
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
            danger = true,
            onDismiss = { deleting = null },
        ) {
            deleting = null
            chats.onDelete(row)
        }
    }
    val listStateHolder = rememberSaveableStateHolder()
    val needle = query.trim()
    LaunchedEffect(needle, activeTab) {
        // Not with every letter: the server looks through everything that was ever said.
        if (needle.length >= ChatSearch.LEAST) delay(SEARCH_AFTER_MS)
        chats.onFind(needle, activeTab)
    }
    HorizontalPager(pager, modifier = Modifier.weight(1f).fillMaxWidth().pushesCard { pager.settledPage == 0 }, flingBehavior = Motion.paging(pager), key = { tabs.getOrNull(it) ?: "" }) { page ->
        val tab = tabs.getOrNull(page)
        listStateHolder.SaveableStateProvider("tab-${tab ?: "main"}") {
            ChatList(tab, state.profiles, view, own, needle, openId, home, onAct = { acting = it }, onOpen = chats.onOpen, onNew = chats.onNew, onShowAll = showAll, onNewGroup = { newGroup = true }, onWaiting = chats.onWaiting, onFind = { chats.onFind(needle, tab) }, onRefresh = onRefresh, listState = if (tab == ChatsView.ALL) wholeList else rememberLazyListState())
        }
    }
}
    // The keyboard lies over it, and uncovers it as it goes.
    AnimatedVisibility(!WindowInsets.isImeVisible, Modifier.align(Alignment.BottomCenter), enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) {
        // Already at the chats, their place in the dock leads home: the whole list, from its top.
        val here = DockModel(dock.news, { tab -> if (tab == DockTab.CHATS) goHome() else dock.onTab(tab) }, dock.onVoice, dock.onMenu)
        CompositionLocalProvider(LocalBackdrop provides backdrop) { Dock(DockTab.CHATS, here) }
    }
}

/** What a bot's chats are up to: one is being answered, or one has something new. */
internal enum class BotPulse { QUIET, UNREAD, RUNNING }

internal fun botPulse(chats: List<ChatRow>): BotPulse = when {
    chats.any { it.running } -> BotPulse.RUNNING
    chats.any { it.unread } -> BotPulse.UNREAD
    else -> BotPulse.QUIET
}

private data class StripBot(val tab: String?, val title: String, val image: ImageBitmap?, val pulse: BotPulse)

/** Where a bot held at [from] and dragged by [dx] stands among [count] bots that are [cell] wide. */
internal fun stripPlace(from: Int, dx: Float, cell: Float, count: Int): Int = (from + (dx / cell).roundToInt()).coerceIn(0, count - 1)

/** [list] with the item at [from] taken out and put in at [to]. */
internal fun <T> moved(list: List<T>, from: Int, to: Int): List<T> = list.toMutableList().apply { add(to, removeAt(from)) }

/**
 * The bots, large, across the top of the list. Picking one shows its chats alone; the others step back.
 * A long press lifts a bot and opens its menu; carried on from there, the menu goes and the bot can be put
 * down anywhere in the row.
 */
@Composable
private fun BotStrip(
    bots: List<StripBot>, activeTab: String?, onArrange: (List<String?>) -> Unit,
    onSettings: (String?) -> Unit, onNewWith: (String?) -> Unit, onCall: (String?) -> Unit, onPick: (String?) -> Unit,
) {
    val cellWidth = 78.dp
    val density = LocalDensity.current
    val cell = with(density) { cellWidth.toPx() }
    val edge = with(density) { 12.dp.toPx() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val calm = LocalCalmMotion.current
    // The bot in the finger, by place, and how far it was carried; [settling] is one just put down.
    var held by remember { mutableIntStateOf(-1) }
    var carried by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableIntStateOf(-1) }
    var rest by remember { mutableFloatStateOf(0f) }
    // The bot whose menu is open, by [MAIN_BOT] or its profile.
    var menuOf by remember { mutableStateOf<String?>(null) }
    val slop = with(density) { 10.dp.toPx() }
    val count = bots.size
    if (held >= count) held = -1
    val target = if (held >= 0) stripPlace(held, carried, cell, count) else -1
    LaunchedEffect(target) { if (target >= 0 && target != held) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    Box(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        LaunchedEffect(activeTab, count) {
            val index = bots.indexOfFirst { it.tab == activeTab }
            if (index < 0 || held >= 0) return@LaunchedEffect
            val start = edge + index * cell
            // Also when a conversation takes some of the row's room, or gives it back.
            snapshotFlow { scroll.viewportSize }.filter { it > 0 }.collectLatest { viewport ->
                if (start < scroll.value || start + cell > scroll.value + viewport) (start - (viewport - cell) / 2).roundToInt().coerceAtLeast(0).let { if (calm) scroll.scrollTo(it) else scroll.animateScrollTo(it, Motion.glide()) }
            }
        }
        // Carried to an end of the row, the bot pulls the row along.
        LaunchedEffect(held) {
            while (held >= 0) {
                withFrameNanos { }
                val middle = edge + held * cell + carried + cell / 2 - scroll.value
                val pull = when {
                    middle < cell * 0.6f -> -1f
                    middle > scroll.viewportSize - cell * 0.6f -> 1f
                    else -> 0f
                }
                if (pull != 0f) carried += scroll.dispatchRawDelta(pull * cell * 0.09f)
            }
        }
        val earlier = stringResource(R.string.chat_bot_move_earlier)
        val later = stringResource(R.string.chat_bot_move_later)
        val settings = stringResource(R.string.bot_settings)
        val latest by rememberUpdatedState(bots)
        // Scrolled near its end, the row comes back as it gets more room. It goes that way with the list, not at once.
        val room = LocalListRoom.current
        val stood = remember { intArrayOf(0) }
        Row(Modifier.fillMaxWidth().graphicsLayer {
            val share = room.share
            if (share <= 0f) stood[0] = scroll.value
            translationX = -(stood[0] - scroll.value).coerceAtLeast(0) * share
        }.horizontalScroll(scroll).padding(horizontal = 12.dp)) {
            bots.forEachIndexed { index, bot ->
                key(bot.tab ?: MAIN_BOT) {
                    val place by rememberUpdatedState(index)
                    val selected = bot.tab == activeTab
                    val lifted = index == held
                    val shade by animateFloatAsState(if (lifted || selected || activeTab == ChatsView.ALL) 1f else 0.34f, Motion.quick(), label = "shade")
                    // The others make room where the held bot would go.
                    val aside = when {
                        held < 0 || lifted -> 0f
                        index in (held + 1)..target -> -cell
                        index in target until held -> cell
                        else -> 0f
                    }
                    val step by animateFloatAsState(aside, if (calm) snap() else Motion.glide(), label = "aside")
                    val press = remember { MutableInteractionSource() }
                    val scale = pressScale(press)
                    val running = stringResource(R.string.chat_state_running)
                    val unread = stringResource(R.string.chat_state_unread)
                    val lift by animateFloatAsState(if (lifted) 1.12f else 1f, Motion.touch(), label = "lift")
                    Column(
                        Modifier.zIndex(if (lifted || index == settling) 1f else 0f).width(cellWidth)
                            .selectable(selected, press, indication = null, role = Role.Tab) { onPick(bot.tab) }
                            .semantics {
                                when (bot.pulse) {
                                    BotPulse.RUNNING -> stateDescription = running
                                    BotPulse.UNREAD -> stateDescription = unread
                                    BotPulse.QUIET -> Unit
                                }
                                customActions = buildList {
                                    add(CustomAccessibilityAction(settings) { onSettings(bot.tab); true })
                                    fun move(label: String, to: Int) = add(CustomAccessibilityAction(label) { onArrange(moved(latest.map { it.tab }, place, to)); true })
                                    if (index > 0) move(earlier, index - 1)
                                    if (index < count - 1) move(later, index + 1)
                                }
                            }
                            .pointerInput(cell) {
                                fun put(cancelled: Boolean) {
                                    val from = held
                                    if (from < 0) return
                                    val to = if (cancelled) from else stripPlace(from, carried, cell, latest.size)
                                    // From where the finger left it, the bot slides into its place.
                                    rest = carried - (to - from) * cell
                                    settling = to
                                    held = -1
                                    carried = 0f
                                    if (to != from) onArrange(moved(latest.map { it.tab }, from, to))
                                    scope.launch {
                                        if (!calm) animate(rest, 0f, animationSpec = Motion.glide(0.5f)) { value, _ -> rest = value }
                                        rest = 0f
                                        settling = -1
                                    }
                                }
                                var nudged = 0f
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        settling = -1
                                        carried = 0f
                                        nudged = 0f
                                        held = place
                                        menuOf = latest.getOrNull(place)?.let { it.tab ?: MAIN_BOT }
                                    },
                                    onDragEnd = { put(cancelled = false) },
                                    onDragCancel = { put(cancelled = true) },
                                ) { change, amount ->
                                    change.consume()
                                    // A finger never rests quite still; only a real move is for the row.
                                    if (menuOf == null) carried += amount.x else {
                                        nudged += amount.x
                                        if (kotlin.math.abs(nudged) > slop) {
                                            menuOf = null
                                            carried = nudged
                                        }
                                    }
                                }
                            }
                            .graphicsLayer {
                                translationX = when {
                                    lifted -> carried
                                    index == settling -> rest
                                    // Once it is put down everybody already has their new place.
                                    held < 0 -> 0f
                                    else -> step
                                }
                            }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.graphicsLayer { scaleX = scale * lift; scaleY = scale * lift; alpha = shade }) {
                            BotAvatar(bot.image, 64.dp, seed = bot.tab, working = bot.pulse == BotPulse.RUNNING)
                            // A picture fills its circle; a drawn face leaves room for its wings, so its edge is further in.
                            val corner = Modifier.align(Alignment.BottomEnd).then(if (bot.image == null) Modifier.offset((-7).dp, (-4).dp) else Modifier)
                            when (bot.pulse) {
                                BotPulse.RUNNING -> BadgeDot(Ink.Green, corner, blinking = true)
                                BotPulse.UNREAD -> BadgeDot(Ink.Accent, corner)
                                BotPulse.QUIET -> Unit
                            }
                        }
                        val name = bot.tab ?: MAIN_BOT
                        InkMenu(menuOf == name, onDismiss = { if (menuOf == name) menuOf = null }) {
                            InkMenuRow(Icons.Rounded.Tune, settings) { menuOf = null; onSettings(bot.tab) }
                            InkMenuRow(Icons.Rounded.EditNote, stringResource(R.string.chat_action_new)) { menuOf = null; onNewWith(bot.tab) }
                            InkMenuRow(Icons.Rounded.Call, stringResource(R.string.chat_bot_call)) { menuOf = null; onCall(bot.tab) }
                        }
                        Text(
                            bot.title,
                            style = InkType.Label.copy(
                                fontSize = 13.5.sp,
                                color = if (selected) Ink.Strong else Ink.Muted,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 7.dp, start = 3.dp, end = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

/** A group has no picture of its own: its first bot, the one that wrote last, stands before the next. [ground] is the colour behind it. */
@Composable
internal fun GroupAvatar(faces: List<RoomFace>, avatar: (String) -> ImageBitmap?, size: Dp, ground: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(size)) {
        if (faces.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(2.dp).clip(CircleShape).background(Ink.Raised), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Group, null, tint = Ink.Text, modifier = Modifier.size(size * 0.48f))
            }
            return@Box
        }
        if (faces.size == 1) return@Box FaceAvatar(faces.first(), avatar, size)
        FaceAvatar(faces[1], avatar, size * 0.6f, Modifier.align(Alignment.TopEnd))
        FaceAvatar(faces[0], avatar, size * 0.76f, Modifier.align(Alignment.BottomStart).clip(CircleShape).background(ground).padding(2.dp))
    }
}

/** The picture of a group's bot, the same it has everywhere else in the app. */
@Composable
internal fun FaceAvatar(face: RoomFace, avatar: (String) -> ImageBitmap?, size: Dp, modifier: Modifier = Modifier, working: Boolean = false) =
    BotAvatar(face.profile?.let(avatar), size, modifier, seed = face.seed, working = working)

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

/** The full list's parts: what is pinned, the bots' group chats, then everything else, each newest first. */
internal fun recentSections(rows: List<ChatRow>, strings: StringResolver): List<Pair<String, List<ChatRow>>> {
    val (pinned, rest) = rows.sortedByDescending { it.lastActiveAt ?: 0.0 }.partition { it.pinned && it.kind != ChatKind.BOT }
    // Groups are few and easily buried under a day's chats, so they stand in a part of their own.
    val (rooms, recent) = rest.partition { it.kind == ChatKind.ROOM }
    return listOf(
        strings.get(R.string.chat_section_pinned) to pinned,
        strings.get(R.string.chat_section_room) to rooms,
        strings.get(R.string.chat_section_recent) to recent,
    ).filter { it.second.isNotEmpty() }
}

/** How many groups the full list shows before the rest is asked for. */
private const val GROUPS_SHOWN = 4

/** How long the field has to rest before the server is asked. */
private const val SEARCH_AFTER_MS = 450L

/** One tab's chats. [tab] is [ChatsView.ALL], null for the main bot, or a bot's profile name. */
/** Pulled down from its top, the list is read again; the sign of it stays until that is done, and does not come up for reading nobody asked for. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Pulled(loading: Boolean, onRefresh: () -> Unit, content: @Composable () -> Unit) {
    var pulled by remember { mutableStateOf(false) }
    val busy by rememberUpdatedState(loading)
    LaunchedEffect(pulled) {
        if (!pulled) return@LaunchedEffect
        withTimeoutOrNull(700) { snapshotFlow { busy }.first { it } }
        withTimeoutOrNull(15_000) { snapshotFlow { busy }.first { !it } }
        pulled = false
    }
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = pulled, onRefresh = { pulled = true; onRefresh() }, state = state, modifier = Modifier.fillMaxSize(),
        indicator = { PullToRefreshDefaults.Indicator(state, pulled, Modifier.align(Alignment.TopCenter), containerColor = Ink.Raised, color = Ink.Text) },
    ) { content() }
}

@Composable
private fun ChatList(
    tab: String?,
    profiles: List<ProfileRow>,
    view: ChatsView,
    own: String?,
    needle: String,
    openId: String?,
    /** Another number each time the user went home: what was opened out in the list is as it was at first. */
    home: Int,
    onAct: (ChatRow) -> Unit,
    onOpen: (ChatRow) -> Unit,
    onNew: () -> Unit,
    onShowAll: () -> Unit,
    onNewGroup: () -> Unit,
    onWaiting: (WaitingChat) -> Unit,
    onFind: () -> Unit,
    onRefresh: () -> Unit,
    listState: LazyListState,
) {
    fun general(row: ChatRow) = if (own != null) row.profile == null || row.profile == own else row.defaultProfile
    val rows = remember(view.chats, tab, own, needle, profiles) {
        // A bot's standing chat is not among the recent chats: it heads its bot's tab and joins the full list.
        val standing = when (tab) {
            ChatsView.ALL -> profiles.mapNotNull { it.chat }
            else -> listOfNotNull(profiles.firstOrNull { if (tab == null) it.own else it.name == tab }?.chat)
        }
        (standing + view.chats
            // A group shows with every bot that is in it, the others with the bot they belong to.
            .filter { row ->
                when {
                    tab == ChatsView.ALL -> true
                    row.kind == ChatKind.ROOM -> row.faces.any { if (tab == null) it.own else it.profile == tab } || (tab == null && row.faces.isEmpty())
                    tab == null -> general(row)
                    else -> row.profile == tab
                }
            }
            .filter { row -> standing.none { it.id == row.id && it.profile == row.profile } })
            .filter { needle.isEmpty() || it.title.orEmpty().contains(needle, true) || it.preview.orEmpty().contains(needle, true) }
    }
    // What the server found besides, in chats the list has no longer or whose hit is further back than their last words.
    val searches = needle.length >= ChatSearch.LEAST
    val found = view.found.takeIf { searches && it.needle == needle }
    val further = remember(found, rows, tab, own) {
        val here = rows.map { it.profile to it.id }.toSet()
        found?.rows.orEmpty().filter { row -> (row.profile to row.id) !in here && (tab == ChatsView.ALL || if (tab == null) general(row) else row.profile == tab) }
    }
    val asking = searches && found?.asking != false
    val strings = rememberStringResolver()
    // Bot chat, app chats, each messaging platform and cron runs are separate sections, in that order.
    val sections = remember(rows, tab, strings) { if (tab == ChatsView.ALL) recentSections(rows, strings) else chatSections(rows, tab, strings) }
    // The parts folded away, by name; a search opens them all.
    var folded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var everyGroup by rememberSaveable(home) { mutableStateOf(false) }
    when {
        rows.isEmpty() && needle.isEmpty() && view.loading -> Box(Modifier.trailing(0.5f).fillMaxSize().padding(top = 48.dp), contentAlignment = Alignment.TopCenter) { LoadingIndicator() }
        rows.isEmpty() && needle.isEmpty() -> Box(Modifier.trailing(0.5f)) {
            EmptyState(
                text = stringResource(R.string.chat_empty_title),
                description = stringResource(R.string.chat_empty_description),
                actionLabel = stringResource(R.string.chat_action_new),
                onAction = onNew,
                seed = tab?.takeUnless { it == ChatsView.ALL },
            )
        }
        rows.isEmpty() && further.isEmpty() && !asking && found?.failed != true -> EmptyState(stringResource(R.string.chat_search_empty))
        else -> {
            // Above everything: nothing goes on there before it is answered. A search is for something else.
            val waiting = if (needle.isNotEmpty()) emptyList() else view.waiting.filter { tab == ChatsView.ALL || it.profile == (tab ?: own) }
            // The groups come over a connection of their own, often after the chats, and stand before them.
            StayAtTop(listState, waiting.isNotEmpty() to sections.firstOrNull()?.first)
            Pulled(view.loading, onRefresh) { LazyColumn(state = listState, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = DOCK_ROOM), modifier = Modifier.fillMaxSize()) {
                if (waiting.isNotEmpty()) item(key = "waiting", contentType = "waiting") {
                    WaitingCard(waiting, profiles, { view.avatars[view.avatarKey(it)] }, own, Modifier.animateItem(Motion.quick(), Motion.glide(IntOffset.VisibilityThreshold), Motion.quick()), onWaiting)
                }
                sections.forEachIndexed { index, (title, all) ->
                    val shut = title in folded && needle.isEmpty()
                    // Many groups do not push the chats off the screen: the latest few, and the rest on request.
                    val groups = tab == ChatsView.ALL && needle.isEmpty() && title == strings.get(R.string.chat_section_room)
                    val long = groups && all.size > GROUPS_SHOWN
                    val adds = groups && !long && view.groupable.size >= RoomProtocol.SIZE.first
                    val chatRows = if (long && !everyGroup) all.take(GROUPS_SHOWN) else all
                    val showAll = index == 0 && tab != ChatsView.ALL
                    item(key = "section-$title", contentType = "section") {
                        if (index > 0 && sections[index - 1].first == strings.get(R.string.chat_section_pinned)) {
                            Box(Modifier.padding(horizontal = 12.dp).padding(top = 6.dp).fillMaxWidth().height(1.dp).background(Ink.Hairline))
                        }
                        SectionTitle(
                            title, "${all.size}", Modifier.padding(start = 12.dp, end = 4.dp, top = if (index == 0) 0.dp else 8.dp),
                            action = when {
                                showAll -> stringResource(R.string.chat_action_show_all)
                                long && !shut -> stringResource(if (everyGroup) R.string.chat_groups_less else R.string.chat_groups_more)
                                adds -> stringResource(R.string.chat_new_group_short)
                                else -> null
                            },
                            onAction = { if (showAll) onShowAll() else if (long) everyGroup = !everyGroup else onNewGroup() },
                            folded = shut, onFold = { folded = if (title in folded) folded - title else folded + title },
                        )
                    }
                    if (!shut) items(chatRows, key = { "${it.kind}/${it.profile}/${it.id}" }, contentType = { "chat" }) { row ->
                        // A chat that is pinned, folded away or written to moves to its place instead of being there at once.
                        Box(Modifier.animateItem(Motion.quick(), Motion.glide(IntOffset.VisibilityThreshold), Motion.quick())) { ChatRowItem(
                            row, view.avatars[view.avatarKey(row.profile ?: own ?: "default")],
                            open = openId != null && row.id == openId,
                            seed = row.profile?.takeUnless { it == own || (own == null && row.defaultProfile) },
                            // Under its own heading a group needs no tag; among the pinned it does.
                            tag = kindTag(row, strings).takeIf { tab == ChatsView.ALL && (row.kind != ChatKind.ROOM || row.pinned) },
                            avatar = { view.avatars[view.avatarKey(it)] },
                            // The full list has a part of its own for these; a bot's list only sorts them first.
                            pin = row.pinned && tab != ChatsView.ALL && row.kind != ChatKind.BOT,
                            // A bot's standing chat is the bot itself; it is not renamed or removed from here.
                            onLongClick = { onAct(row) }.takeIf { row.kind != ChatKind.BOT },
                        ) { onOpen(row) } }
                    }
                }
                if (further.isNotEmpty()) {
                    item(key = "section-found", contentType = "section") {
                        SectionTitle(stringResource(R.string.chat_found_title), "${further.size}", Modifier.padding(start = 12.dp, end = 4.dp, top = if (sections.isEmpty()) 0.dp else 8.dp))
                    }
                    items(further, key = { "found/${it.profile}/${it.id}" }, contentType = { "chat" }) { row ->
                        ChatRowItem(
                            row, view.avatars[view.avatarKey(row.profile ?: own ?: "default")], open = openId != null && row.id == openId,
                            seed = row.profile?.takeUnless { it == own || (own == null && row.defaultProfile) }, tag = kindTag(row, strings), pin = false,
                            avatar = { view.avatars[view.avatarKey(it)] }, onLongClick = null,
                        ) { onOpen(row) }
                    }
                }
                if (asking) item(key = "found-asking", contentType = "found-state") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) { LoadingIndicator(label = stringResource(R.string.chat_found_asking)) }
                } else if (found?.failed == true) item(key = "found-failed", contentType = "found-state") {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.chat_found_failed), style = InkType.Label, modifier = Modifier.weight(1f))
                        PillButton(stringResource(R.string.assistant_action_retry_short), filled = false, onClick = onFind)
                    }
                }
            } }
        }
    }
}

/** The chats that wait for an answer, on top of the list. */
@Composable
private fun WaitingCard(waiting: List<WaitingChat>, profiles: List<ProfileRow>, avatar: (String) -> ImageBitmap?, own: String?, modifier: Modifier, onOpen: (WaitingChat) -> Unit) {
    Column(modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 10.dp)) {
        Row(Modifier.padding(start = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusDot(Ink.Accent, blinking = false)
            Text(stringResource(R.string.waiting_title), style = InkType.Label.copy(color = Ink.Accent, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 7.dp))
        }
        Card {
            waiting.forEachIndexed { index, chat ->
                if (index > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Ink.Hairline))
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(chat) }.padding(start = 12.dp, end = 14.dp, top = 11.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BotAvatar(avatar(chat.profile), 42.dp, seed = chat.profile.takeUnless { it == own })
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(stringResource(if (chat.approval) R.string.waiting_approval else R.string.waiting_question), style = InkType.Row, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(profiles.firstOrNull { it.name == chat.profile }?.title ?: chat.profile, chat.title).joinToString(" · "),
                            style = InkType.Label.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Chevron()
                }
            }
        }
    }
}

/** What a long press on a chat offers. */
@Composable
private fun ChatSheet(row: ChatRow, onDismiss: () -> Unit, onRename: () -> Unit, onPin: () -> Unit, onArchive: () -> Unit, onDelete: () -> Unit) {
    InkSheet(onDismiss) {
        Text(row.title ?: stringResource(R.string.chat_untitled), style = InkType.Title, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 16.dp))
        // A group is ended or given other bots in Desktop; its name and its place are this phone's to change too.
        if (row.kind == ChatKind.ROOM) {
            InkGroup {
                InkRow(Icons.Rounded.Edit, stringResource(R.string.chat_sheet_rename), onClick = onRename)
                InkRow(Icons.Rounded.PushPin, stringResource(if (row.pinned) R.string.chat_sheet_unpin else R.string.chat_sheet_pin), onClick = onPin)
            }
            return@InkSheet
        }
        InkGroup {
            InkRow(Icons.Rounded.Edit, stringResource(R.string.chat_sheet_rename), onClick = onRename)
            InkRow(Icons.Rounded.PushPin, stringResource(if (row.pinned) R.string.chat_sheet_unpin else R.string.chat_sheet_pin), onClick = onPin)
            InkRow(Icons.Rounded.Archive, stringResource(R.string.chat_sheet_archive), stringResource(R.string.chat_sheet_archive_detail), onClick = onArchive)
        }
        Spacer(Modifier.height(12.dp))
        InkGroup { InkRow(Icons.Rounded.DeleteOutline, stringResource(R.string.chat_sheet_delete), danger = true, onClick = onDelete) }
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var title by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(current, androidx.compose.ui.text.TextRange(0, current.length))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val ready = title.text.isNotBlank() && title.text.trim() != current
    InkDialog(onDismiss) {
        Text(stringResource(R.string.chat_sheet_rename), style = InkType.Title)
        val label = stringResource(R.string.chat_sheet_rename)
        BasicTextField(
            title, { title = it.copy(text = it.text.take(120)) }, singleLine = true, textStyle = InkType.Body,
            cursorBrush = SolidColor(Ink.Accent),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = label }.clip(RoundedCornerShape(18.dp)).background(if (Ink.dark) Ink.Raised else Ink.Fill)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.chat_action_cancel), filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
            PillButton(stringResource(R.string.chat_rename_confirm), filled = true, modifier = Modifier.weight(1f).alpha(if (ready) 1f else 0.4f)) { if (ready) onRename(title.text.trim()) }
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

/** Something was shared from another app: which bot is it for? */
@Composable
internal fun ShareSheet(what: String, bots: List<ProfileRow>, avatar: (String) -> ImageBitmap?, onDismiss: () -> Unit, onKeep: (() -> Unit)? = null, onPick: (ProfileRow) -> Unit) {
    InkSheet(onDismiss) {
        Text(stringResource(R.string.share_title), style = InkType.Title, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        Text(what, style = InkType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
        // A link need not go to a bot at once: it can wait to be read.
        if (onKeep != null) InkGroup(Modifier.padding(bottom = 10.dp)) { InkRow(Icons.Rounded.BookmarkAdd, stringResource(R.string.read_keep), stringResource(R.string.read_keep_detail), onClick = onKeep) }
        if (bots.isEmpty()) Text(stringResource(R.string.share_no_bots), style = InkType.Body, modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 16.dp))
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
            items(bots, key = { it.name }) { bot ->
                BotPick(bot.title, selected = false, role = Role.Button, onClick = { onPick(bot) }) { BotAvatar(avatar(bot.name), 46.dp, seed = bot.name.takeUnless { bot.own }) }
            }
        }
    }
}

/** A new group: who is in it, and what it is called. Without a name it takes those of its bots. */
@Composable
private fun NewGroupSheet(bots: List<ProfileRow>, avatar: (String) -> ImageBitmap?, onDismiss: () -> Unit, onCreate: (String, List<ProfileRow>) -> Unit) {
    var name by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(emptyList<ProfileRow>()) }
    val ready = picked.size in RoomProtocol.SIZE
    InkSheet(onDismiss) {
        Text(stringResource(R.string.chat_new_group), style = InkType.Title, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
        if (bots.size < RoomProtocol.SIZE.first) {
            Text(stringResource(R.string.chat_new_group_cannot), style = InkType.Body, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp))
            return@InkSheet
        }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.Fill).padding(horizontal = 16.dp, vertical = 14.dp)) {
            val label = stringResource(R.string.chat_new_group_name)
            if (name.isEmpty()) Text(picked.joinToString(", ") { it.title }.ifEmpty { label }, style = InkType.Body.copy(color = Ink.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                name, { name = it.take(60) }, singleLine = true, textStyle = InkType.Body, cursorBrush = SolidColor(Ink.Accent),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            )
        }
        Text(stringResource(R.string.chat_new_group_hint, RoomProtocol.SIZE.first, RoomProtocol.SIZE.last), style = InkType.Meta, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp))
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
            items(bots, key = { it.name }) { bot ->
                val chosen = bot in picked
                BotPick(bot.title, chosen, role = Role.Checkbox, onClick = {
                    if (chosen) picked = picked - bot else if (picked.size < RoomProtocol.SIZE.last) picked = picked + bot
                }) { BotAvatar(avatar(bot.name), 46.dp, seed = bot.name.takeUnless { bot.own }) }
            }
        }
        PillButton(stringResource(R.string.chat_new_group_create), filled = true, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).alpha(if (ready) 1f else 0.4f)) {
            if (ready) onCreate(name.trim().ifEmpty { picked.joinToString(", ") { it.title }.take(RoomProtocol.MAX_NAME) }, picked)
        }
    }
}

@Composable
private fun BotPick(title: String, selected: Boolean, onClick: () -> Unit, role: Role = Role.RadioButton, face: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(BlockShape)
            .background(if (selected) Ink.Fill else Color.Transparent)
            .selectable(selected, role = role, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        face()
        Text(title, style = InkType.Row, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp).weight(1f))
        if (selected) Icon(Icons.Rounded.Check, stringResource(R.string.chat_selected), tint = Ink.Text, modifier = Modifier.padding(start = 10.dp).size(20.dp))
    }
}

@Composable
private fun ChatRowItem(row: ChatRow, image: ImageBitmap?, open: Boolean, seed: String?, tag: String?, pin: Boolean, avatar: (String) -> ImageBitmap?, onLongClick: (() -> Unit)?, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val strings = rememberStringResolver()
    val ground = animateColorAsState(if (open) Ink.FillStrong else Ink.FillStrong.copy(alpha = 0f), Motion.quick(), label = "open")
    val running = stringResource(R.string.chat_state_running)
    val unread = stringResource(R.string.chat_state_unread)
    Row(
        Modifier.fillMaxWidth().clip(BlockShape).drawBehind { drawRect(ground.value) }
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = if (onLongClick != null) stringResource(if (row.kind == ChatKind.ROOM) R.string.chat_row_long_click_group_label else R.string.chat_row_long_click_label) else null,
                onLongClick = onLongClick?.let { act -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); act() } },
            )
            // Dots and bold letters say it to the eye.
            .semantics { if (row.running) stateDescription = running else if (row.unread) stateDescription = unread }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The owning bot's picture, or the face its name gives it. A group is nobody's own chat: it shows its bots.
        Box {
            if (row.kind == ChatKind.ROOM) GroupAvatar(row.faces, avatar, 46.dp, ground = if (open) Ink.FillStrong else Ink.Backdrop) else BotAvatar(image, 46.dp, seed = seed, working = row.running)
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).growing(), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.title ?: stringResource(R.string.chat_untitled), style = InkType.Row.copy(fontWeight = if (row.unread) FontWeight.Bold else FontWeight.Medium),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (tag != null) Text(tag, style = InkType.Meta.copy(fontSize = 11.5.sp, lineHeight = 14.sp), maxLines = 1,
                        modifier = Modifier.padding(start = 7.dp).clip(CircleShape).background(if (open) Ink.Raised else Ink.FillStrong).padding(horizontal = 7.dp, vertical = 2.dp))
                }
                Row(Modifier.trailing(), verticalAlignment = Alignment.CenterVertically) {
                    if (pin) Icon(Icons.Rounded.PushPin, stringResource(R.string.chat_pinned_cd), tint = Ink.Muted, modifier = Modifier.padding(start = 8.dp).size(13.dp))
                    row.lastActiveAt?.let { Text(ago(it, strings), style = InkType.Label.copy(fontSize = 13.sp), maxLines = 1, modifier = Modifier.padding(start = if (pin) 5.dp else 8.dp)) }
                }
            }
            Row(Modifier.padding(top = 2.dp).heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(row.preview.orEmpty(), style = InkType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).growing())
                // Dots while an answer is being written; a coloured dot until an answer that came is read.
                if (row.running) TypingDots(Modifier.trailing().padding(start = 12.dp), color = Ink.Green, dot = 5.dp)
                else if (row.unread) Box(Modifier.trailing().padding(start = 12.dp)) { StatusDot(Ink.Accent, blinking = false, size = 9.dp) }
            }
        }
    }
}

/**
 * A conversation's top bar, each part floating on its own: the list on the left, who it is with in the
 * middle, and the conversation's own action on the right. A tap on the name opens [menu].
 */
@Composable
internal fun ConversationBar(
    title: String,
    link: AssistantLink,
    onList: () -> Unit,
    modifier: Modifier = Modifier,
    turnId: String? = null,
    work: BotWork? = null,
    face: (@Composable () -> Unit)? = null,
    /** Where a tap on the picture leads, if not to the menu as well. */
    onFace: (() -> Unit)? = null,
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Box(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Box(Modifier.align(Alignment.TopStart)) { RoundIcon(Icons.Rounded.DragHandle, stringResource(R.string.chat_list_cd), filled = true, onClick = onList) }
        Box(Modifier.align(Alignment.TopCenter).padding(horizontal = 58.dp)) {
            var open by remember { mutableStateOf(false) }
            val press = remember { MutableInteractionSource() }
            val scale = pressScale(press)
            val label = stringResource(R.string.chat_action_more)
            Column(
                Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
                    .then(if (menu != null) Modifier.clickable(press, indication = null, onClickLabel = label, role = Role.Button) { open = true } else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally,
                // The name sits over the picture's lower edge.
                verticalArrangement = Arrangement.spacedBy(if (face != null) (-9).dp else 0.dp),
            ) {
                if (face != null) {
                    val page = stringResource(R.string.bot_settings)
                    Box(if (onFace != null) Modifier.clip(CircleShape).clickable(onClickLabel = page, role = Role.Button, onClick = onFace) else Modifier) { face() }
                }
                Column(
                    Modifier.padding(top = if (face != null) 0.dp else 6.dp).glass(CircleShape, 6.dp).padding(horizontal = 16.dp, vertical = if (face != null) 4.dp else 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(title, style = InkType.Row.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // Connected and quiet needs no words; writing an answer or a broken link does.
                    if (turnId != null || link != AssistantLink.Ready) LinkStatus(link, turnId, work)
                }
            }
            if (menu != null) InkMenu(open, onDismiss = { open = false }) { menu { open = false } }
        }
        Box(Modifier.align(Alignment.TopEnd)) { trailing() }
    }
}

/**
 * A conversation that fills the screen behind its floating controls: [content] gets the room they take
 * as its padding, so its first and last lines can be scrolled clear of them.
 */
@Composable
internal fun ConversationFrame(
    bar: @Composable (Modifier) -> Unit,
    footer: @Composable (Modifier) -> Unit,
    content: @Composable (PaddingValues, Backdrop?) -> Unit,
) {
    val backdrop = rememberBackdrop()
    val density = LocalDensity.current
    var top by remember { mutableIntStateOf(0) }
    var bottom by remember { mutableIntStateOf(0) }
    val topDp = with(density) { top.toDp() }
    val bottomDp = with(density) { bottom.toDp() }
    Box(Modifier.fillMaxSize()) {
        content(PaddingValues(start = 14.dp, end = 14.dp, top = topDp + 10.dp, bottom = bottomDp + 10.dp), backdrop)
        EdgeFade(topDp + 18.dp, Modifier.align(Alignment.TopCenter), top = true)
        EdgeFade(bottomDp + 26.dp, Modifier.align(Alignment.BottomCenter), top = false)
        CompositionLocalProvider(LocalBackdrop provides backdrop) {
            bar(Modifier.align(Alignment.TopCenter).onSizeChanged { top = it.height })
            footer(Modifier.align(Alignment.BottomCenter).onSizeChanged { bottom = it.height }.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)))
        }
    }
}

@Composable
private fun ChatPane(
    state: AssistantState,
    draft: String,
    mode: AssistantMode,
    photos: List<String>,
    preparing: Int,
    models: ModelChoice,
    actions: AssistantActions,
    limits: BotLimits?,
    inSight: Boolean,
    bot: Bot?,
    onList: () -> Unit,
    onNew: () -> Unit,
) {
    val fresh = state.storedId == null && state.turns.isEmpty()
    val page = LocalBotPage.current
    ConversationFrame(
        bar = { modifier ->
            ConversationBar(
                title = state.title ?: bot?.name?.takeIf { fresh } ?: stringResource(if (fresh) R.string.chat_action_new else R.string.chat_title_default),
                link = state.link,
                onList = onList,
                modifier = modifier,
                turnId = state.activeTurn?.id,
                work = state.activeTurn?.work,
                // A new chat shows the face large, in the middle of the screen.
                face = if (fresh) null else ({ BotAvatar(bot?.image, 58.dp, seed = bot?.seed, working = state.activeTurn != null) }),
                onFace = page,
                menu = { close ->
                    if (page != null) InkMenuRow(Icons.Rounded.Tune, stringResource(R.string.bot_settings)) { close(); page() }
                    if (!fresh) InkMenuRow(Icons.Rounded.EditNote, stringResource(R.string.chat_action_new)) { close(); onNew() }
                },
            ) {
                actions.onVoice?.let { call -> RoundIcon(Icons.Rounded.Call, stringResource(R.string.chat_action_voice_start), filled = true, onClick = call) }
            }
        },
        footer = { modifier ->
            Column(modifier) {
                LimitNotice(limits, inSight)
                Footer(state, draft, mode, photos, preparing, conversation = true, keepsKeyboard = true, actions = actions)
            }
        },
    ) { padding, backdrop ->
        val spoken = state.history.isNotEmpty() || state.turns.isNotEmpty() || state.requests.isNotEmpty()
        when {
            spoken || state.opening -> Arriving(state.openedId, here = spoken, waiting = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() } }) {
                Conversation(state, replaceable = false, actions = actions, padding = padding, backdrop = backdrop)
            }
            // It scrolls where it does not fit: on its side with the keyboard up, or in large letters.
            else -> Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                BotAvatar(bot?.image, 116.dp, seed = bot?.seed)
                Text(stringResource(R.string.chat_greeting_prompt), style = InkType.Display, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 18.dp, bottom = 16.dp))
                ModelChip(models, actions)
            }
        }
    }
}

/**
 * Over the field: that the bot's provider has little left, and when there is more again. It is said once and goes by
 * itself, or with a tap; what is left can always be seen on the bot's model page. [inSight]: the chat is what the user sees.
 */
@Composable
private fun LimitNotice(limits: BotLimits?, inSight: Boolean) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(java.time.Instant.now()) }
    WhileShown(limits) {
        while (limits != null) {
            now = java.time.Instant.now()
            delay(60_000)
        }
    }
    val near = remember(limits, now) { LimitProtocol.nearly(limits, now) }
    var told by remember(near?.key, near?.empty) { mutableStateOf(near == null || LimitTold.read(context, near.key)?.covers(near, now) == true) }
    val putAway = {
        told = true
        if (near != null) LimitTold.keep(context, near.key, LimitTold.of(near, now))
    }
    WhileShown(near?.key, near?.empty, told, inSight) {
        if (told || !inSight) return@WhileShown
        delay(LIMIT_SHOWN_MS)
        putAway()
    }
    val shown = near != null && !told
    val close = stringResource(R.string.limits_close)
    AnimatedVisibility(shown, enter = Motion.unfold(LocalCalmMotion.current), exit = Motion.fold(LocalCalmMotion.current), modifier = Modifier.padding(horizontal = 16.dp)) {
        Row(
            Modifier.padding(bottom = 8.dp).glass(CircleShape).clickable(onClickLabel = close, role = Role.Button, onClick = putAway).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(Ink.Amber, blinking = false)
            Text(kept(near?.words.orEmpty(), near != null), style = InkType.Label.copy(fontWeight = FontWeight.Medium, color = Ink.Text), maxLines = 2, modifier = Modifier.padding(start = 9.dp))
        }
    }
}

/** Long enough to be read twice. */
private const val LIMIT_SHOWN_MS = 10_000L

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
