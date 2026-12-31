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

    /** Every tab the screen said it went to. */
    val tabs = mutableStateListOf<String?>()

    /** Every file that was asked for. */
    val saved = mutableStateListOf<String>()

    /** Every picture that was asked for in a group, after the profile it was asked of. */
    val asked = mutableStateListOf<String>()

    private val rows = List(60) { i ->
        ChatRow("c$i", "가짜 대화 $i", "마지막으로 나눈 이야기의 첫 줄이 여기에 길게 보입니다 $i", lastActiveAt = 1_700_000_000.0 - i * 600, profile = if (i % 6 == 0) "main" else bots[i % 6 - 1].name, defaultProfile = i % 6 == 0, running = news && i == 0, unread = news && i == 1)
    }

    @Composable
    fun Screen() {
        val actions = AssistantActions(
            onDraft = {}, onMode = {}, onModel = {}, onEffort = {}, onBrowseModels = {}, onSend = {}, onStop = {}, onAgain = {}, onClose = {},
            onNewChat = {}, onRetry = {}, onApprove = { _, _ -> }, onOpenApp = {}, onReplace = {}, onPickPhotos = {}, onTakePhoto = {}, onRemovePhoto = { saved += "without $it" }, thumbnail = { null },
            saveFile = { path, said -> saved += path; said(SAVING) },
            botFiles = BotFiles({ profile, path, said -> saved += "$profile:$path"; said(SAVING) }, { profile, source, done -> asked += "$profile:$source"; done(null); {} }, { _, _, done -> done(false) }),
        )
        val chats = ChatsActions(
            onOpen = { pane = Pane.CHAT; peek = true }, onNew = {}, onTab = { tab = it; tabs += it }, onDelete = {}, onRename = { _, _ -> }, onPin = { _, _ -> }, onArchive = {}, onPoll = {},
            onNoticeShown = {}, onBackToList = { pane = Pane.LIST }, onResume = { pane = Pane.CHAT }, onRefresh = {}, onMenu = { pane = Pane.MENU }, onVoice = {}, onExit = {}, onHome = { peek = false },
        )
        val menu = MenuActions({ pane = it }, {}, { _, _ -> }, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}, onRefreshChats = { saved += "read again" }, onNoticeShown = {})
        val room = RoomScreenModel(RoomState(link = AssistantLink.Ready, driver = true, open = group), "", RoomActions({}, {}, {}, {}, {}, {}, {}, onNoticeShown = {}, onFile = { message, file, said -> saved += "${message.eventId}:${file.name}"; said(SAVING) }))
        HermesTheme {
            ChatScreen(
                state, "", AssistantMode.ASK, photos, 0, ModelChoice(emptyList(), ChatSetup(), Catalog()), actions,
                ChatsView(rows, false, emptyMap(), { it }, tab, pane, peek = peek), chats,
                MenuView(Listing(), Listing(), plugins = Listing(), mcpCatalog = Listing(), installing = emptySet(), archived = Listing(), notice = null), menu, room,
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
