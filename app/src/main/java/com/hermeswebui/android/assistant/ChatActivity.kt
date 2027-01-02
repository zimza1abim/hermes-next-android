package com.hermeswebui.android.assistant

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.hermeswebui.android.MainActivity
import com.hermeswebui.android.assistant.voice.CallBarHost
import com.hermeswebui.android.assistant.voice.LiveController
import com.hermeswebui.android.assistant.voice.VoiceActivity
import com.hermeswebui.android.assistant.voice.VoiceSettingsActivity
import com.hermeswebui.android.background.HermesKeepAliveService
import java.io.File
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The native chats: every earlier chat and a full conversation, on the gateway socket alone. No
 * Webapp page is loaded. Started by `hermes://chats` or an explicit intent.
 */
class ChatActivity : com.hermeswebui.android.SecureNativeActivity() {
    private val controller by lazy { AssistantController.obtainChats(this) }
    /** The bot group chats, on their own socket. */
    private val rooms by lazy { RoomController.obtain(this) }
    private val pane = mutableStateOf(Pane.LIST)
    private val admin by lazy { HermesAdmin(this) }
    private val fonts = kotlinx.coroutines.flow.MutableStateFlow(Listing<FontChoice>())
    private val tab = mutableStateOf<String?>(ChatsView.ALL)
    private val listNotice = mutableStateOf<String?>(null)
    /** The bot the open tab stands for; the full list and the main bot's tab are the server's own profile. */
    private val tabProfile: String? get() = tab.value?.takeUnless { it == ChatsView.ALL }
    private var captureUri: Uri? = null
    private val pickPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        uris.forEach(controller::addImage)
    }
    private val pickRoomPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(RoomUploads.MOST)) { rooms.attach(it) }
    private val pickFiles = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { AssistantCommon.attach(this, controller, it) }
    private val pickRoomFiles = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { rooms.attach(it) }
    private var roomWait: kotlinx.coroutines.Job? = null
    /** Whether the open conversation's edge shows beside the list; the home button puts it away until a chat is opened. */
    private val peek = mutableStateOf(true)
    /** Where the bot's page was opened from, and goes back to. */
    private var botFrom = Pane.LIST
    /** The bot a picture is being picked for: another can be open by the time it is there. */
    private val pickBotPicture = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val profile = bots.view.value.profile
        if (uri == null || profile.isEmpty()) return@registerForActivityResult
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val picture = runCatching { AssistantImages.picture(applicationContext, uri) }.getOrNull()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                when {
                    picture == null -> android.widget.Toast.makeText(applicationContext, "사진을 읽지 못했어요", android.widget.Toast.LENGTH_SHORT).show()
                    profile == bots.view.value.profile -> cropping.value = profile to picture
                }
            }
        }
    }

    /** The picture that was picked for a bot, by its profile, while the user chooses what of it is shown. */
    private val cropping = mutableStateOf<Pair<String, android.graphics.Bitmap>?>(null)

    private fun cropped(profile: String, picture: android.graphics.Bitmap, crop: Crop) {
        cropping.value = null
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val made = AssistantImages.avatar(picture, crop)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { if (profile == bots.view.value.profile) bots.setPicture(made) }
        }
    }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val uri = captureUri
        if (taken && uri != null) controller.addImage(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        edgeToEdge()
        super.onCreate(savedInstanceState)
        HermesFonts.preload(applicationContext)
        ListPrefs.preload(applicationContext)
        RoutineAlerts.preload(applicationContext)
        captureUri = savedInstanceState?.getString(STATE_CAPTURE)?.let(Uri::parse)
        val restored = savedInstanceState?.getString(STATE_PANE)?.let { name -> Pane.entries.firstOrNull { it.name == name } } ?: Pane.LIST
        // After the process was killed the chat itself is gone, so its screen would open blank: the list shows instead.
        val chatGone = restored == Pane.CHAT && controller.state.value.let { it.storedId == null && it.turns.isEmpty() && !it.opening }
        val roomGone = restored == Pane.ROOM && rooms.state.value.open == null
        // A bot's page is opened again on the bot it showed; it goes back to the list, whatever was under it.
        val bot = savedInstanceState?.getString(STATE_BOT)?.takeIf { it.isNotEmpty() }
        pane.value = if (chatGone || roomGone || (restored.ofBot && bot == null)) Pane.LIST else restored
        if (restored.ofBot && bot != null) bots.open(bot)
        // Before anything is read: some of it is about the bot whose tab this is.
        if (savedInstanceState != null) tab.value = savedInstanceState.getString(STATE_TAB)
        load(pane.value)
        controller.loadAvatars()
        // A call made from the list ends over it: the chat with its summary is what is there when the call screen
        // goes. A list that is being used stays where it is.
        lifecycleScope.launch {
            LiveController.recorded.collect {
                if (pane.value != Pane.LIST || lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@collect
                shownRow = leftRow?.takeIf { it.id == controller.state.value.openedId }
                pane.value = Pane.CHAT
            }
        }
        if (savedInstanceState == null) openFrom(intent)
        setContent {
            val state by controller.state.collectAsState()
            val draft by controller.draft.collectAsState()
            val mode by controller.mode.collectAsState()
            val photos by controller.pendingImages.collectAsState()
            val preparing by controller.preparing.collectAsState()
            val favourites by controller.favourites.collectAsState()
            val setup by controller.setup.collectAsState()
            val catalog by controller.catalog.collectAsState()
            val chats by controller.chats.collectAsState()
            val loading by controller.chatsLoading.collectAsState()
            val avatars by controller.avatars.collectAsState()
            val fontList by fonts.collectAsState()
            val cron by admin.cron.collectAsState()
            val cronRuns by admin.cronRuns.collectAsState()
            val results by inbox.results.collectAsState()
            val readingView by reading.view.collectAsState()
            val waitingChats by waiting.chats.collectAsState()
            val foundChats by search.found.collectAsState()
            val discoverView by discover.view.collectAsState()
            val limitsView by limits.view.collectAsState()
            // The bot of the open chat: what it has left is looked up when its chat is opened, and not again for a while.
            val talking = state.profile ?: state.profiles.firstOrNull { it.own }?.name
            LaunchedEffect(talking, currentPaneIsChat()) { if (talking != null && currentPaneIsChat()) limits.read(talking) }
            val botView by bots.view.collectAsState()
            // A model that was changed here counts at once.
            val botModel = botView.detail?.model
            LaunchedEffect(botView.profile, botModel) { if (botModel != null) limits.moved(botView.profile, botModel.provider) }
            val kanbanView by kanban.view.collectAsState()
            val artifactsView by artifacts.view.collectAsState()
            val currentPeek = peek.value
            val notice by admin.notice.collectAsState()
            val plugins by admin.plugins.collectAsState()
            val mcpCatalog by admin.mcpCatalog.collectAsState()
            val installing by admin.installing.collectAsState()
            val archived by admin.archived.collectAsState()
            val roomState by rooms.state.collectAsState()
            val roomDraft by rooms.draft.collectAsState()
            // Group chats join the list as rows of their own kind; they are opened by the room controller.
            val pinnedRooms = ListPrefs.pinnedRooms
            val roomsRead = ListPrefs.roomsRead
            val speakers = ListPrefs.speakers
            val listed = remember(chats, roomState.rooms, state.profiles, pinnedRooms, roomsRead, speakers) {
                chats + roomState.rooms.map { room -> RoomProtocol.row(room, roster(room, state.profiles).faces, room.id in pinnedRooms, roomUnread(room, roomsRead), speakers[room.id]) }
            }
            // Once the bots are known, what their routines brought shows as a dot on the dock.
            val botNames = remember(state.profiles) { state.profiles.map { it.name } }
            // A routine that ran since then may have brought something.
            val ran = remember(cron.rows) { cron.rows.mapNotNull { it.lastRun }.maxOrNull() }
            LaunchedEffect(botNames, ran) {
                inbox.refresh(botNames)
                // The server notes the end of a run a moment before it files what came of it.
                if (ran != null) {
                    kotlinx.coroutines.delay(2_500)
                    inbox.refresh(botNames)
                }
            }
            // The chats got through to the server, so it was not the sign-in that kept the groups from it.
            LaunchedEffect(state.link) { if (state.link == AssistantLink.Ready && (rooms.state.value.link == AssistantLink.SignedOut || rooms.state.value.link == AssistantLink.Unsupported)) rooms.retry() }
            LaunchedEffect(state.profiles) { rooms.setProfiles(state.profiles.filterNot { it.own }.map { it.name }) }
            LaunchedEffect(roomState.rooms, roomState.open?.lastAt, roomState.open?.room?.id) { ListPrefs.noteRooms(applicationContext, roomState.rooms, roomState.open) }
            val currentTab = tab.value
            val currentPane = pane.value
            val currentListNotice = listNotice.value
            val modelChoice = remember(favourites, setup, catalog) { ModelChoice(favourites, setup, catalog) }
            val botOrder = ListPrefs.botOrder
            val groupable = remember(state.profiles, roomState.link, roomState.driver, roomState.seatable) {
                if (roomState.link != AssistantLink.Ready || roomState.driver != true) emptyList()
                else state.profiles.filter { bot -> roomState.seatable?.contains(bot.name) ?: true }
            }
            // What became of a group is said where the user is: in the room, or over the list.
            val shownNotice = currentListNotice ?: roomState.notice?.takeIf { currentPane == Pane.LIST }
            LaunchedEffect(currentPane) { if (currentPane == Pane.CHAT) peek.value = true }
            val work = remember(kanbanView, artifactsView, notice) { WorkPages(kanbanView, kanbanActions, artifactsView.copy(notice = artifactsView.notice ?: notice), artifactActions) }
            val chatsView = remember(listed, loading, avatars, currentTab, currentPane, shownNotice, botOrder, groupable, currentPeek, waitingChats, foundChats) {
                ChatsView(listed, loading, avatars, controller::avatarKey, currentTab, currentPane, shownNotice, botOrder, groupable, currentPeek, waitingChats, foundChats)
            }
            val menuView = remember(fontList, cron, cronRuns, plugins, mcpCatalog, installing, archived, notice, results) {
                MenuView(fontList, cron, cronRuns, plugins, mcpCatalog, installing, archived, notice, results)
            }
            val roomFiles by rooms.uploads.files.collectAsState()
            val roomModel = remember(roomState, roomDraft, roomFiles) { RoomScreenModel(roomState, roomDraft, roomActions, roomFiles) }
            Box {
                // While a picture is fitted nothing behind it is read out.
                Box(if (cropping.value != null) Modifier.clearAndSetSemantics { } else Modifier) { ChatScreen(
                state = state,
                draft = draft,
                mode = mode,
                photos = photos,
                preparing = preparing,
                models = modelChoice,
                actions = actions,
                view = chatsView,
                chats = chatsActions,
                menu = menuView,
                menuActions = menuActions,
                room = roomModel,
                botView = botView,
                botActions = botActions,
                work = work,
                routines = routineActions,
                reading = readingView,
                readingActions = readingActions,
                limits = limitsView,
                discover = discoverView,
                discoverActions = discoverActions,
                later = later.value,
                onLater = { later.value = it },
                ) }
                cropping.value?.let { (profile, picture) -> PictureCropPage(picture, onCancel = { cropping.value = null }) { cropped(profile, picture, it) } }
                shared.value?.let { share ->
                    ChatTheme {
                        ShareSheet(
                            what = remember(share) { described(share) },
                            bots = sortBotsByRecentActivity(state.profiles.ifEmpty { BotDirectory.known(applicationContext) }, chats),
                            avatar = { avatars[controller.avatarKey(it)] },
                            onDismiss = { shared.value = null },
                            onKeep = remember(share) { share.sharedText?.takeIf { share.fileUris.isEmpty() }?.let(ReadNote::linkIn) }?.let { (link, title) -> { keepForLater(link, title) } },
                            onPick = { bot -> shareWith(bot, share) },
                        )
                    }
                }
                // A running call is visible from the conversation it was started in, and one tap returns.
                CallBarHost(modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter))
            }
        }
    }

    private val chatsActions by lazy {
        ChatsActions(
            onOpen = ::open,
            onNew = { if (controller.selectProfile(tabProfile, leave = true)) pane.value = Pane.CHAT else listNotice.value = NOT_NOW_CALL },
            onTab = { tab.value = it },
            onDelete = { row ->
                // Gone from the list at once; a refusal puts it back by reading the list again.
                val open = controller.state.value.openedId == row.id
                if (open) controller.selectProfile(controller.state.value.profile, leave = true)
                edit(row) { null }
                admin.deleteChat(row) { gone -> settled(if (gone) "대화를 지웠어요" else "지우지 못했어요. 실행 중인 대화일 수 있어요") }
            },
            onRename = { row, title ->
                if (row.kind == ChatKind.ROOM) rooms.rename(row.id, title) else {
                    edit(row) { it.copy(title = title) }
                    admin.changeChat(row, ChatChange(title = title)) { ok -> settled(if (ok) "이름을 바꿨어요" else "이름을 바꾸지 못했어요") }
                }
            },
            onPin = { row, pinned ->
                // The server has no pin for a group; this phone keeps it.
                if (row.kind == ChatKind.ROOM) {
                    ListPrefs.pinRoom(applicationContext, row.id, pinned)
                    if (pane.value == Pane.LIST) listNotice.value = if (pinned) "맨 위에 고정했어요" else "고정을 풀었어요"
                } else {
                    edit(row) { it.copy(pinned = pinned) }
                    admin.changeChat(row, ChatChange(pinned = pinned)) { ok ->
                        settled(if (!ok) "바꾸지 못했어요" else if (pinned) "맨 위에 고정했어요" else "고정을 풀었어요")
                    }
                }
            },
            onArchive = { row ->
                edit(row) { null }
                admin.changeChat(row, ChatChange(archived = true)) { ok -> settled(if (ok) "보관했어요. 메뉴의 보관한 대화에 있어요" else "보관하지 못했어요") }
            },
            onPoll = { if (!controller.chatsLoading.value) controller.refreshChats() },
            onNoticeShown = { if (listNotice.value != null) listNotice.value = null else rooms.noticeShown() },
            onBackToList = {
                pane.value = Pane.LIST
                val read = shownRow
                shownRow = null
                leftRow = read
                // An answer that came while the chat was open was read here; the list is read after that is stored.
                inbox.refresh(controller.state.value.profiles.map { it.name })
                if (read != null && !controller.state.value.busy) markRead(read) { controller.refreshChats() } else controller.refreshChats()
            },
            onResume = {
                pane.value = Pane.CHAT
                shownRow = leftRow
                leftRow?.let(::markRead)
            },
            onRefresh = {
                controller.refreshChats()
                controller.refreshProfiles()
                rooms.refresh()
            },
            // A picked bot is who gets the call; over the full list it is the open conversation's.
            onVoice = { VoiceActivity.start(this, if (tab.value == ChatsView.ALL) controller.state.value.profile else tabProfile) },
            onHome = { peek.value = false },
            onFind = { needle, tab ->
                val bots = controller.state.value.profiles
                search.find(needle, if (tab == null) bots.filter { it.own }.map { it.name } else if (tab == ChatsView.ALL) bots.map { it.name } else listOf(tab))
            },
            onLookWaiting = { waiting.look(controller.state.value.profiles.map { it.name }) },
            onWaiting = { chat ->
                open(
                    controller.chats.value.firstOrNull { it.id == chat.id && (it.profile == null || it.profile == chat.profile) }
                        ?: ChatRow(chat.id, chat.title, null, null, profile = chat.profile, defaultProfile = BotDirectory.isOwn(applicationContext, chat.profile)),
                )
            },
            onNewWith = { name -> if (controller.selectProfile(name, leave = true)) pane.value = Pane.CHAT else listNotice.value = NOT_NOW_CALL },
            onCall = { name -> VoiceActivity.start(this, name) },
            onExit = ::finish,
            onBotOrder = { ListPrefs.orderBots(applicationContext, it) },
            onNewGroup = { name, bots ->
                rooms.create(name, bots) { id -> if (!isFinishing && !isDestroyed && pane.value == Pane.LIST && rooms.open(id)) pane.value = Pane.ROOM }
            },
        )
    }

    private fun roster(room: RoomRow, profiles: List<ProfileRow>) = RoomRoster.of(room.members, profiles, getString(com.hermeswebui.android.R.string.room_mention_all))

    private val roomActions by lazy {
        RoomActions(
            onBack = {
                rooms.close()
                pane.value = Pane.LIST
            },
            onDraft = { rooms.draft.value = it },
            // What is typed names the bots; the server is told their handles.
            onSend = { askForNotificationsOnce(); rooms.state.value.open?.let { view -> rooms.send(roster(view.room, controller.state.value.profiles)::toServer) } },
            onResend = rooms::resend,
            onWithdraw = rooms::withdraw,
            onRetry = rooms::retry,
            onOpenApp = ::openApp,
            onStop = rooms::stopRoom,
            onContinue = rooms::continueDiscussion,
            onRetryTask = rooms::retryTask,
            onApproveTask = rooms::approveTask,
            onNoticeShown = rooms::noticeShown,
            onBot = ::openBot,
            onPick = { photos -> runCatching { if (photos) pickRoomPhotos.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) else pickRoomFiles.launch("*/*") } },
            onTakeOut = rooms.uploads::remove,
            onFile = { message, file, said -> rooms.state.value.open?.let { RoomFiles.save(applicationContext, rooms, it.room, message, file, said) } },
        )
    }

    /**
     * Opens [row]. Whatever is still on its way is left behind: an answer goes on at the server, and a
     * question that never left the phone is handed back to the field. Only a live call keeps its chat.
     */
    private fun open(row: ChatRow) {
        if (row.kind == ChatKind.ROOM) {
            if (rooms.open(row.id)) pane.value = Pane.ROOM
            return
        }
        if (!controller.openChat(row, leave = true)) {
            listNotice.value = NOT_NOW_CALL
            return
        }
        pane.value = Pane.CHAT
        shownRow = row
        markRead(row)
    }

    /** The chat on screen, so what arrives while it is read is not left marked unread. */
    private var shownRow: ChatRow? = null
    /** The chat whose edge shows beside the list, so bringing it back goes on where it was left. */
    private var leftRow: ChatRow? = null

    /** Tells the server the chat was read, so it stops blinking here and on other devices. */
    private fun markRead(row: ChatRow, done: () -> Unit = {}) {
        if (row.kind == ChatKind.BOT || row.kind == ChatKind.ROOM) return done()
        edit(row) { it.copy(unread = false) }
        admin.changeChat(row, ChatChange(unread = false)) { done() }
    }

    /** Shared from another app and waiting for a bot to be picked. */
    private val shared = mutableStateOf<com.hermeswebui.android.data.SharePayload?>(null)

    private fun described(share: com.hermeswebui.android.data.SharePayload): String {
        val photos = share.fileUris.count { SharedToBot.isPhoto(applicationContext, it) }
        val files = share.fileUris.size - photos
        return listOfNotNull(
            if (photos > 0) getString(com.hermeswebui.android.R.string.share_photos, photos) else null,
            if (files > 0) getString(com.hermeswebui.android.R.string.share_files, files) else null,
            share.sharedText?.replace(Regex("\\s+"), " ")?.take(200),
        ).joinToString(" · ")
    }

    /** A new chat with [bot], with what was shared in its field: nothing is sent before the user says so. */
    private fun shareWith(bot: ProfileRow, share: com.hermeswebui.android.data.SharePayload) {
        shared.value = null
        if (!controller.selectProfile(bot.name.takeUnless { bot.own }, leave = true)) {
            listNotice.value = NOT_NOW_CALL
            return
        }
        shownRow = null
        pane.value = Pane.CHAT
        share.sharedText?.let { controller.setDraft(SharedToBot.joined(controller.draft.value, it)) }
        AssistantCommon.attach(this, controller, share.fileUris)
    }

    /** A notification or the quick panel names the chat to show, by its stored id; another app shares something. */
    private fun openFrom(intent: Intent?) {
        SharedToBot.read(applicationContext, intent)?.let { share ->
            pane.value = Pane.LIST
            shared.value = share
            return
        }
        intent?.getStringExtra(EXTRA_ROOM)?.takeIf { it.isNotBlank() && it.length <= 200 }?.let { id ->
            pane.value = Pane.LIST
            roomWait?.cancel()
            // The groups are read anew when the app was gone; the one that was tapped opens as soon as it is there.
            roomWait = lifecycleScope.launch {
                val known = kotlinx.coroutines.withTimeoutOrNull(ROOM_WAIT_MS) { rooms.state.first { state -> state.rooms.any { it.id == id } } }
                if (pane.value != Pane.LIST) return@launch
                if (known != null && rooms.open(id)) pane.value = Pane.ROOM else listNotice.value = "그룹 대화를 찾지 못했어요"
            }
            return
        }
        val bot = intent?.getStringExtra(EXTRA_BOT)?.takeIf { it.isNotBlank() && it.length <= 200 }
        val id = intent?.getStringExtra(EXTRA_CHAT)?.takeIf { it.isNotBlank() && it.length <= 200 }
        if (id == null) {
            // A bot's own shortcut: its chats.
            if (bot != null) {
                pane.value = Pane.LIST
                tab.value = bot.takeUnless { BotDirectory.isOwn(applicationContext, it) }
            }
            return
        }
        fun known() = controller.chats.value.firstOrNull { it.id == id } ?: controller.state.value.profiles.mapNotNull { it.chat }.firstOrNull { it.id == id }
        val row = known()
        if (row != null) open(row)
        // Its bot is in the list; a chat the list does not have is tried as one of the main bot's.
        else controller.refreshChats {
            if (!isFinishing && !isDestroyed) open(known() ?: ChatRow(id, null, null, null, profile = bot, defaultProfile = bot == null || BotDirectory.isOwn(applicationContext, bot)))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFrom(intent)
    }

    /** Shows a change in the list before the server answers; null takes the row out. */
    private fun edit(row: ChatRow, change: (ChatRow) -> ChatRow?) {
        controller.chats.value = controller.chats.value.mapNotNull { if (it.id == row.id && it.profile == row.profile) change(it) else it }
    }

    /** The server answered: say so, and read the list as it now is. */
    private fun settled(text: String) {
        listNotice.value = text
        controller.refreshChats()
    }

    private val menuActions by lazy {
        MenuActions(
            onPane = { next ->
                pane.value = next
                load(next)
            },
            onPickFont = { choice ->
                Thread {
                    val ok = runCatching { HermesFonts.pick(applicationContext, choice) }.isSuccess
                    if (!ok) runOnUiThread {
                        if (!isFinishing && !isDestroyed) android.widget.Toast.makeText(this, "글꼴을 바꾸지 못했어요", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }.start()
            },
            onCronPaused = admin::setCronPaused,
            onCronRun = admin::runCron,
            onCronRuns = admin::loadCronRuns,
            onCronRunsClose = admin::clearCronRuns,
            onCronDelete = admin::deleteCron,
            onInstall = { admin.install(it, tabProfile) },
            onUnarchive = { row ->
                admin.archived.value = admin.archived.value.let { list -> list.copy(rows = list.rows.filterNot { it.id == row.id && it.profile == row.profile }) }
                admin.changeChat(row, ChatChange(archived = false)) { ok ->
                    admin.notice.value = if (ok) "대화 목록으로 꺼냈어요" else "꺼내지 못했어요"
                    admin.refreshArchived()
                    controller.refreshChats()
                }
            },
            onRefresh = ::load,
            onAppSettings = {
                startActivity(com.hermeswebui.android.launcher.AppShortcuts.settingsIntent(this)
                    .putExtra(com.hermeswebui.android.launcher.AppShortcuts.EXTRA_FROM_CHATS, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            onWebapp = ::openApp,
            onVoiceSettings = { startActivity(android.content.Intent(this, VoiceSettingsActivity::class.java)) },
            onRefreshChats = {
                controller.refreshChats()
                controller.refreshProfiles()
                rooms.refresh()
            },
            onNoticeShown = { admin.notice.value = null },
        )
    }

    /** Reads what [next] shows; each list keeps its last rows while it refreshes. */
    private fun load(next: Pane) {
        when (next) {
            Pane.CRON, Pane.BOT_CRON -> readRoutines()
            Pane.INSTALL -> admin.refreshCatalogs(tabProfile)
            Pane.ARCHIVE -> admin.refreshArchived()
            Pane.FONT -> {
                fonts.value = fonts.value.copy(loading = true)
                val app = applicationContext
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val found = HermesFonts.installed(app)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        if (!isFinishing && !isDestroyed) fonts.value = Listing(found)
                    }
                }
            }
            Pane.KANBAN, Pane.BOT_KANBAN -> {
                kanban.closeCard()
                kanban.open()
            }
            Pane.ARTIFACTS, Pane.BOT_ARTIFACTS -> readArtifacts(next)
            else -> if (next.ofBot) { if (next == Pane.BOT_MODEL) limits.read(bots.view.value.profile); bots.refresh(next) }
        }
    }

    /** What is to be read is this server's own; its folder is one on its machine. */
    private val reading by lazy { ReadLaterController(http, rooms::ask, ReadLaterPrefs(applicationContext)) }

    private val readingActions by lazy {
        ReadLaterActions(
            onRefresh = reading::refresh, onStop = reading::stop, onLookAgain = reading::lookAgain, onOpen = reading::open, onRead = reading::setRead,
            onSave = { link, title -> reading.save(link, title) }, onSum = reading::ask,
            onSource = { item ->
                val opened = item.source?.let { url -> AssistantMarkdown.isSafeWebUrl(url) && runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess }
                if (opened != true) reading.say("이 주소를 열 수 없어요")
            },
            onFile = { item -> admin.download(applicationContext, item.path, item.path.substringAfterLast('/'), null, null) { reading.say(it) } },
            onTalk = { item ->
                if (controller.selectProfile(reading.view.value.bot, leave = true)) {
                    shownRow = null
                    pane.value = Pane.CHAT
                    controller.setDraft(getString(com.hermeswebui.android.R.string.read_talk_about, item.title, item.path) + "\n\n")
                } else reading.say(NOT_NOW_CALL)
            },
            onLook = reading::look, onLookedAway = reading::lookedAway, onPick = reading::pick, onSums = reading::setSums, onBot = reading::setBot, onNoticeShown = reading::noticeShown,
        )
    }

    /** A link that was shared is kept where the user sees it; without a folder yet it waits until there is one. */
    private fun keepForLater(link: String, title: String?) {
        shared.value = null
        reading.save(link, title)
        later.value = true
        pane.value = Pane.READ
    }

    /** Whether what is to be read is open in discover, instead of what is looked into. */
    private val later = mutableStateOf(false)
    private val discover by lazy { DiscoverController(http, rooms::ask, ReadLaterPrefs(applicationContext)) }

    private val discoverActions by lazy {
        DiscoverActions(
            onStart = discover::start, onPlaces = discover::readPlaces, onApprove = discover::approve, onRevise = discover::revise, onAgain = discover::again, onStop = discover::stop, onSeen = discover::seen,
            onForget = { item ->
                discover.forget(item.id)
                // The chat it happened in goes too; one that is gone already is as good.
                item.chat?.let { chat -> admin.deleteChat(ChatRow(chat, item.question, null, null, profile = item.profile)) { gone -> if (!gone) discover.say("서버의 대화는 지우지 못했어요") } }
            },
            onLook = discover::look,
            onTalk = { item -> item.chat?.let { openRun(it, item.question, item.profile) } },
            onShare = { item ->
                val text = listOfNotNull(item.question, item.conclusion?.let(AssistantMarkdown::shared), item.body?.let(AssistantMarkdown::shared), item.sources.takeIf { it.isNotEmpty() }?.joinToString("\n") { "[${it.n}] ${it.title} ${it.url}" }).joinToString("\n\n")
                runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, item.question).putExtra(Intent.EXTRA_TEXT, text), null)) }
            },
            onSource = { source -> if (!AssistantMarkdown.isSafeWebUrl(source.url) || runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.url))) }.isFailure) discover.say("이 주소를 열 수 없어요") },
            onNoticeShown = discover::noticeShown,
        )
    }

    private val limits by lazy { LimitsController(rooms::ask, { wait, then -> lifecycleScope.launch { kotlinx.coroutines.delay(wait); then() } }) }
    private fun currentPaneIsChat() = pane.value == Pane.CHAT

    private var waitingFrom: String? = null
    private val waiting by lazy { WaitingChats(rooms::ask) { if (!controller.chatsLoading.value) controller.refreshChats() } }

    private val search by lazy { ChatSearch(http) }

    private val inbox by lazy { RoutineInbox(rooms::ask) }

    private fun readRoutines() {
        admin.refreshCron()
        inbox.refresh(controller.state.value.profiles.map { it.name })
    }

    private val routineActions by lazy {
        RoutineActions(
            onSave = { draft, job, done -> admin.saveRoutine(draft, job, done) },
            onRing = admin::ring,
            onResult = { result ->
                openRun(result.chat, result.name, result.profile)
                // Opening it reads it; one that was marked unread by hand is only put right by the inbox itself.
                if (pane.value == Pane.CHAT) inbox.read(result)
            },
            onRun = { job, run -> openRun(run.id, job.name, job.profile) },
            onRepair = { job ->
                if (controller.selectProfile(job.profile?.takeUnless { BotDirectory.isOwn(applicationContext, it) }, leave = true)) {
                    shownRow = null
                    pane.value = Pane.CHAT
                    controller.setDraft(listOfNotNull(getString(com.hermeswebui.android.R.string.routine_repair_ask, job.name), job.lastError?.take(600)).joinToString("\n\n"))
                } else admin.notice.value = NOT_NOW_CALL
            },
        )
    }

    /** Opens the chat a routine's run left. */
    private fun openRun(chat: String, title: String, profile: String?) {
        open(
            controller.chats.value.firstOrNull { it.id == chat && (profile == null || it.profile == null || it.profile == profile) }
                ?: ChatRow(chat, title, null, null, profile = profile, defaultProfile = profile == null || BotDirectory.isOwn(applicationContext, profile), kind = ChatKind.CRON),
        )
        // A call keeps its chat; that is said over the list, where the user is not.
        if (pane.value != Pane.CHAT) admin.notice.value = listNotice.value.also { listNotice.value = null }
    }

    /** The settings of the bot whose page is open. */
    private val bots by lazy {
        BotSettings(
            rpc = rooms::ask,
            http = { method, path, body, done -> if (admin.call(method, path, body, done) == null) done(null) },
            changed = { controller.refreshProfiles() },
            pictured = { profile, data -> if (data != null) controller.keepAvatar(profile, data) else controller.dropAvatar(profile) },
        )
    }

    private val http: (String, String, org.json.JSONObject?, (com.hermeswebui.android.webapp.HttpAnswer) -> Unit) -> Unit = { method, path, body, done -> admin.send(method, path, body, done) }

    private val kanban by lazy {
        val prefs = getSharedPreferences("hermes_kanban", MODE_PRIVATE)
        KanbanController(http, prefs.getString("board", null)) { prefs.edit().putString("board", it).apply() }
    }

    private val kanbanActions by lazy {
        KanbanActions(
            onShow = kanban::show, onRefresh = kanban::refresh, onOpenCard = kanban::openCard, onCloseCard = kanban::closeCard, onReadCard = kanban::readCard,
            onAdd = kanban::add, onMove = kanban::move, onAssign = kanban::assign, onWrite = kanban::write, onPriority = kanban::setPriority,
            onComment = kanban::comment, onDelete = kanban::delete, onNoticeShown = kanban::noticeShown,
        )
    }

    private val artifacts by lazy {
        ArtifactsController(http, { java.io.File(cacheDir, "artifacts-${ServerMark.current(this).orEmpty()}.json") }, kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1).asExecutor(), androidx.core.content.ContextCompat.getMainExecutor(this))
    }

    private fun readArtifacts(pane: Pane) {
        val only = bots.view.value.profile.takeIf { pane == Pane.BOT_ARTIFACTS }
        fun read() = artifacts.refresh(controller.chats.value + controller.state.value.profiles.mapNotNull { it.chat }, only)
        if (controller.chats.value.isNotEmpty()) read() else controller.refreshChats { if (!isFinishing && !isDestroyed) read() }
    }

    private val artifactActions by lazy {
        ArtifactActions(
            onRefresh = { readArtifacts(pane.value) },
            onStop = { artifacts.stop() },
            picture = { item, whole, done -> controller.loadPicture(item.value, item.profile, if (whole) AssistantMedia.SCREEN else AssistantMedia.TILE, done) },
            onSave = { item, done -> controller.saveImage(item.value, item.profile, done) },
            onDownload = { item -> admin.download(applicationContext, item.value, item.name, item.profile, item.chat) },
            onOpenLink = { url ->
                val opened = AssistantMarkdown.isSafeWebUrl(url) && runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess
                if (!opened) artifacts.say("이 주소를 열 수 없어요")
            },
            onCopy = { text ->
                getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Hermes", text))
                artifacts.say("복사했어요")
            },
            onOpenChat = { item ->
                val rows = controller.chats.value + controller.state.value.profiles.mapNotNull { it.chat }
                open(rows.firstOrNull { it.id == item.chat && it.profile == item.profile }
                    ?: ChatRow(item.chat, item.chatTitle, null, null, profile = item.profile, defaultProfile = item.profile == null || BotDirectory.isOwn(applicationContext, item.profile)))
            },
            onNoticeShown = { artifacts.say(null); admin.notice.value = null },
        )
    }

    /** Opens a bot's page over what is on screen; null is the server's own bot. */
    private fun openBot(name: String?) {
        val profile = name?.takeUnless { it == ChatsView.ALL } ?: controller.state.value.profiles.firstOrNull { it.own }?.name ?: BotDirectory.known(applicationContext).firstOrNull { it.own }?.name
        if (profile == null) {
            val said = "봇 목록을 아직 읽지 못했어요. 연결된 뒤에 다시 해 보세요"
            if (pane.value == Pane.LIST) listNotice.value = said else android.widget.Toast.makeText(this, said, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (!pane.value.ofBot) botFrom = pane.value
        bots.open(profile)
        admin.refreshCron()
        pane.value = Pane.BOT
    }

    private val botActions by lazy {
        BotActions(
            onOpen = ::openBot,
            onLeave = { pane.value = botFrom },
            onRefresh = { if (it == Pane.BOT) admin.refreshCron(); if (it == Pane.BOT_MODEL) limits.read(bots.view.value.profile, anew = true); bots.refresh(it) },
            onSpares = bots::setSpares,
            onNoticeShown = bots::noticeShown,
            onRename = bots::rename,
            onPickPicture = {
                runCatching { pickBotPicture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    .onFailure { android.widget.Toast.makeText(this, "사진 선택기를 열지 못했어요", android.widget.Toast.LENGTH_SHORT).show() }
            },
            onClearPicture = bots::clearPicture,
            onModel = bots::pickModel,
            onDropQuestion = bots::dropQuestion,
            onEffort = bots::setEffort,
            onSwitch = bots::switch,
            onAddMcp = bots::addMcp,
            onRemoveMcp = bots::removeMcp,
            onTryMcp = bots::tryMcp,
            onSoul = bots::saveSoul,
            onDescription = bots::saveDescription,
            onReadMemory = bots::readMemory,
            onSaveMemory = bots::saveMemory,
            onForget = bots::forget,
            onUsageDays = bots::readUsage,
        )
    }

    private val actions by lazy {
        AssistantActions(
            onDraft = controller::setDraft,
            onMode = { controller.mode.value = it },
            onModel = controller::chooseModel,
            onEffort = controller::chooseEffort,
            onBrowseModels = controller::loadCatalog,
            onSend = { send() },
            onSendNow = { send(now = true) },
            onSteer = controller::steer,
            onStop = controller::stop,
            onAgain = controller::again,
            onClose = { pane.value = Pane.LIST },
            onNewChat = {
                if (!controller.selectProfile(controller.state.value.profile, leave = true)) listNotice.value = NOT_NOW_CALL
            },
            onRetry = controller::retry,
            onApprove = controller::approve,
            onAllow = controller::allow,
            onAnswerClarify = controller::answerClarify,
            onOpenApp = ::openApp,
            onReplace = {},
            onPickPhotos = ::pickPhotos,
            onPickFiles = ::pickFiles,
            fileName = controller::fileName,
            onTakePhoto = ::takePhoto,
            onRemovePhoto = controller::removeImage,
            thumbnail = controller::thumbnail,
            loadImage = controller::loadImage,
            saveImage = controller::saveImage,
            saveFile = { path, said -> controller.state.value.let { admin.download(applicationContext, path, AssistantMedia.fileName(path), it.profile, it.storedId, said) } },
            botFiles = BotFiles(
                save = { profile, path, said -> admin.download(applicationContext, path, AssistantMedia.fileName(path), profile, null, said) },
                load = { profile, source, done -> controller.loadPicture(source, profile, AssistantMedia.SCREEN, done) },
                keep = { profile, source, done -> controller.saveImage(source, profile, done) },
            ),
            onSlash = controller::loadSlash,
            onVoice = { VoiceActivity.start(this, controller.state.value.profile) },
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        captureUri?.let { outState.putString(STATE_CAPTURE, it.toString()) }
        outState.putString(STATE_PANE, pane.value.name)
        outState.putString(STATE_TAB, tab.value)
        outState.putString(STATE_BOT, bots.view.value.profile)
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { com.hermeswebui.android.update.AppUpdateNotice.look(applicationContext) }
        com.hermeswebui.android.webapp.WebappGatewayCoordinator.obtain(this).startBesideChats()
        controller.show(true)
        rooms.show(true)
        controller.refreshChats()
        controller.refreshProfiles()
        inbox.refresh(controller.state.value.profiles.map { it.name })
        reading.serverMayHaveChanged()
        discover.serverMayHaveChanged()
        discover.look()
        ServerMark.current(this).let { if (it != waitingFrom) { waitingFrom = it; waiting.clear(); limits.clear(); search.find("", emptyList()) } }
    }

    override fun onStop() {
        controller.show(false)
        rooms.show(false)
        super.onStop()
    }

    override fun onDestroy() {
        admin.close()
        super.onDestroy()
    }

    private fun pickPhotos() {
        runCatching { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            .onFailure { android.widget.Toast.makeText(this, "사진 선택기를 열지 못했어요", android.widget.Toast.LENGTH_SHORT).show() }
    }

    private fun pickFiles() {
        runCatching { pickFiles.launch("*/*") }.onFailure { android.widget.Toast.makeText(this, com.hermeswebui.android.R.string.assistant_file_pick_failed, android.widget.Toast.LENGTH_SHORT).show() }
    }

    private fun takePhoto() {
        runCatching {
            val uri = AssistantCommon.prepareCaptureUri(this, "chat-")
            captureUri = uri
            takePhoto.launch(uri)
        }.onFailure {
            android.widget.Toast.makeText(this, "카메라를 열지 못했어요", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun send(now: Boolean = false) {
        askForNotificationsOnce()
        AssistantCommon.sendDraft(controller, now)
    }

    /**
     * An answer that comes after the app is left needs Android's permission to be told. The Webapp page asks for
     * it too, but somebody who only ever uses these screens never sees that page. Asked once, with the first
     * question, when it is clear what for; after that it is the user's to change in Settings.
     */
    private fun askForNotificationsOnce() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
        if (com.hermeswebui.android.background.HermesKeepAliveService.canPostNotifications(this)) return
        val settings = com.hermeswebui.android.data.SettingsRepository(applicationContext)
        if (settings.hasRequestedNotificationPermission() || !settings.getWebappBackgroundSettings().keepAlive) return
        settings.markNotificationPermissionRequested()
        runCatching { askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    }

    /** Sign-in and the questions this screen cannot answer yet still go through the Webapp page. */
    private fun openApp() {
        startActivity(AssistantCommon.openWebappIntent(this, controller.state.value, forceWebapp = true))
    }

    companion object {
        /** The stored id of the chat to open. */
        const val EXTRA_CHAT = "chat"
        /** The profile of the bot [EXTRA_CHAT] belongs to; alone, the bot whose chats to show. */
        const val EXTRA_BOT = "bot"
        /** The id of a group chat to open. */
        const val EXTRA_ROOM = "room"
        private const val ROOM_WAIT_MS = 20_000L
        private const val NOT_NOW_CALL = "통화 중에는 다른 대화를 열 수 없어요"
        private const val STATE_CAPTURE = "capture"
        private const val STATE_PANE = "pane"
        private const val STATE_TAB = "tab"
        private const val STATE_BOT = "bot"
    }
}
