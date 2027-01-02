package com.hermeswebui.android.assistant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The chats screen with bots and chats that exist nowhere: no server is asked for anything. */
internal class MadeUpChats(private val state: AssistantState = OPEN, private val group: RoomView? = null, private val photos: List<String> = emptyList(), private val news: Boolean = false) {
    var pane by mutableStateOf(Pane.LIST)
    var peek by mutableStateOf(true)
    var tab by mutableStateOf<String?>(ChatsView.ALL)

    /** How many new chats were asked for. */
    var begun = 0

    /** Every tab the screen said it went to. */
    val tabs = mutableStateListOf<String?>()

    /** Every file that was asked for. */
    val saved = mutableStateListOf<String>()

    /** Every allowance that was given for longer than once. */
    val allowed = mutableStateListOf<com.hermeswebui.android.webapp.ApprovalChoice>()

    /** Every picture that was asked for in a group, after the profile it was asked of. */
    val asked = mutableStateListOf<String>()

    /** The routines, what they brought, and what is said when one is saved; null is that it worked. */
    var jobs by mutableStateOf(emptyList<CronJob>())
    var runs by mutableStateOf(emptyList<CronRun>())
    var results by mutableStateOf(emptyList<RoutineResult>())
    var refusal by mutableStateOf<String?>(null)
    val drafts = mutableStateListOf<RoutineDraft>()

    var waiting by mutableStateOf(emptyList<WaitingChat>())

    /** What the server has for the words in the search field, and how it is looked for. */
    var found by mutableStateOf(ChatsFound())
    var find: (String) -> ChatsFound = { ChatsFound(it) }

    /** Chats that come after the others. */
    var late by mutableStateOf(emptyList<ChatRow>())

    /** What is looked into, and which half of discover is open. */
    var discover by mutableStateOf(DiscoverView())
    var hasPlaces = listOf(DiscoverPlace.WEB, DiscoverPlace.PAPERS)
    var reads by mutableStateOf(false)

    /** A bot's page, and what each bot has left at its providers. */
    var bot by mutableStateOf(BotView())
    var limits by mutableStateOf(emptyMap<String, BotLimits>())

    /** What goes with the message to the group. */
    var uploads by mutableStateOf(emptyList<RoomUpload>())

    /** What is to be read, and what was done with it. */
    var reading by mutableStateOf(ReadLaterView())

    private val rows = List(60) { i ->
        ChatRow("c$i", "가짜 대화 $i", "마지막으로 나눈 이야기의 첫 줄이 여기에 길게 보입니다 $i", lastActiveAt = 1_700_000_000.0 - i * 600, profile = if (i % 6 == 0) "main" else bots[i % 6 - 1].name, defaultProfile = i % 6 == 0, running = news && i == 0, unread = news && i == 1)
    }

    @Composable
    fun Screen() {
        val actions = AssistantActions(
            onDraft = {}, onMode = {}, onModel = {}, onEffort = {}, onBrowseModels = {}, onSend = {}, onStop = {}, onAgain = {}, onClose = {},
            onNewChat = {}, onRetry = {}, onApprove = { _, _ -> }, onOpenApp = {}, onReplace = {}, onPickPhotos = {}, onTakePhoto = {}, onRemovePhoto = { saved += "without $it" }, thumbnail = { null },
            onAllow = { _, choice -> allowed += choice },
            onPickFiles = { saved += "pick files" }, fileName = { it.takeIf { "." in it } }, saveFile = { path, said -> saved += path; said(SAVING) },
            botFiles = BotFiles({ profile, path, said -> saved += "$profile:$path"; said(SAVING) }, { profile, source, done -> asked += "$profile:$source"; done(null); {} }, { _, _, done -> done(false) }),
        )
        val chats = ChatsActions(
            onOpen = { pane = Pane.CHAT; peek = true }, onNew = { begun++ }, onTab = { tab = it; tabs += it }, onDelete = {}, onRename = { _, _ -> }, onPin = { _, _ -> }, onArchive = {}, onPoll = {},
            onNoticeShown = {}, onBackToList = { pane = Pane.LIST }, onResume = { pane = Pane.CHAT }, onRefresh = {}, onVoice = {}, onExit = {}, onHome = { peek = false }, onWaiting = { saved += "answer ${it.id}" }, onFind = { needle, tab -> if (needle.isNotEmpty()) saved += "find $needle in $tab"; found = find(needle) },
        )
        val menu = MenuActions({ pane = it }, {}, { job, paused -> saved += "${job.id} paused $paused" }, { saved += "${it.id} run" }, {}, {}, { saved += "${it.id} deleted" }, {}, {}, {}, {}, {}, {}, onRefreshChats = { saved += "read again" }, onNoticeShown = {})
        val room = RoomScreenModel(RoomState(link = AssistantLink.Ready, driver = true, open = group), "", RoomActions({}, {}, {}, {}, {}, {}, {}, onNoticeShown = {}, onFile = { message, file, said -> saved += "${message.eventId}:${file.name}"; said(SAVING) },
            onPick = { saved += if (it) "pick photos" else "pick files" }, onTakeOut = { id -> uploads = uploads.filterNot { it.id == id } }), uploads)
        HermesTheme {
            ChatScreen(
                state, "", AssistantMode.ASK, photos, 0, ModelChoice(emptyList(), ChatSetup(), Catalog()), actions,
                ChatsView(rows + late, false, emptyMap(), { it }, tab, pane, peek = peek, waiting = waiting, found = found), chats,
                MenuView(Listing(), Listing(jobs), Listing(runs), plugins = Listing(), mcpCatalog = Listing(), installing = emptySet(), archived = Listing(), notice = null, results = results), menu, room,
                botView = bot, botActions = BotActions(onSpares = { spares -> saved += "spares ${spares.map { it.model }}"; bot = bot.copy(spares = spares) }),
                limits = limits,
                discover = discover,
                discoverActions = DiscoverActions(
                    onStart = { question, kind, places, profile -> saved += "start $question ${kind.id} ${places.map { it.id }} $profile" }, onPlaces = { discover = discover.copy(places = discover.places + (it to if (it == "nova") hasPlaces else listOf(DiscoverPlace.WEB))) },
                    onApprove = { saved += "go $it" }, onRevise = { id, wish -> saved += "revise $id $wish" }, onAgain = { saved += "again $it" }, onStop = { saved += "stop $it" }, onSeen = { saved += "seen $it" },
                    onForget = { item -> saved += "forget ${item.id}"; discover = discover.copy(items = discover.items - item) }, onTalk = { saved += "talk ${it.id}" }, onSource = { saved += "source ${it.url}" },
                ),
                later = reads, onLater = { reads = it },
                reading = reading,
                readingActions = ReadLaterActions(
                    onOpen = { saved += "open ${it.path}" }, onRead = { item, read -> saved += "${item.path} read $read" }, onSave = { link, title -> saved += "save $link $title" }, onSum = { saved += "sum ${it.path}" },
                    onSource = { saved += "source ${it.source}" }, onFile = { saved += "file ${it.path}" }, onTalk = { saved += "talk ${it.path}" }, onPick = { reading = reading.copy(folder = it, looking = null) },
                    onLook = { reading = reading.copy(looking = ReadFolder(if (it == "~") "/home" else it, listOf("/home/책", "/home/글"), 3)) }, onLookedAway = { reading = reading.copy(looking = null) },
                ),
                routines = RoutineActions(
                    onSave = { draft, job, done -> drafts += draft; saved += "save ${job?.id}"; done(refusal) }, onRing = { job, rings -> saved += "${job.id} rings $rings" },
                    onResult = { saved += "result ${it.chat}" }, onRun = { _, run -> saved += "run ${run.id}" }, onRepair = { saved += "${it.id} repair" },
                ),
            )
        }
    }

    companion object {
        const val SAVING = "받는 중"

        private val bots = listOf("nova" to "노바", "luna" to "루나", "mir" to "미르", "sol" to "솔", "haru" to "하루").map { ProfileRow(it.first, it.second, hasAvatar = false) }

        /** The conversation that is open unless a test brings its own. */
        val OPEN = AssistantState(
            link = AssistantLink.Ready, storedId = "c0", title = "열린 대화", profile = "main",
            profiles = listOf(ProfileRow("main", "메인", own = true, hasAvatar = false)) + bots,
            history = List(12) { HistoryRow(if (it % 2 == 0) HistoryRole.USER else HistoryRole.ASSISTANT, "가짜 메시지 $it. 화면이 움직이는 동안 그릴 것이 있어야 합니다.") },
        )
    }
}
