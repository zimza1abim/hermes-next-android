package com.hermeswebui.android.assistant

import com.hermeswebui.android.webapp.ApprovalChoice
import com.hermeswebui.android.webapp.GatewayEvent
import com.hermeswebui.android.webapp.GatewayMonitorMachine
import com.hermeswebui.android.webapp.RpcId
import com.hermeswebui.android.webapp.TicketResult
import com.hermeswebui.android.webapp.TurnOutcome

/** What the user asked for; the panel turns it into the prompt text it sends. */
enum class AssistantMode { ASK, SEARCH, TRANSLATE, SUMMARY }

/** What a new chat is created with; null fields are Hermes's own settings. */
data class ChatSetup(val model: AssistantModel? = null, val effort: String? = null)

/** A model the chat is created with, as Hermes names it: provider slug and model id. */
data class AssistantModel(val provider: String, val model: String) {
    /** The `provider::model` form Hermes stores favourites in. */
    val key: String get() = "$provider::$model"

    companion object {
        fun parse(key: String): AssistantModel? {
            val provider = key.substringBefore("::", "").trim()
            val model = key.substringAfter("::", "").trim()
            return if (provider.isEmpty() || model.isEmpty()) null else AssistantModel(provider, model)
        }
    }
}

/** A chat in the list. [id] is the durable id `session.resume` opens. */
data class ChatRow(
    val id: String,
    val title: String?,
    val preview: String?,
    /** Unix seconds. */
    val lastActiveAt: Double?,
    val running: Boolean = false,
    val pinned: Boolean = false,
    /** The profile that owns it, and whether that is the default profile. */
    val profile: String? = null,
    val defaultProfile: Boolean = true,
    val kind: ChatKind = ChatKind.CHAT,
    /** A messaging thread's platform (`telegram`, `discord`, ...). */
    val source: String? = null,
    /** Something was written in it after it was last read, on any device. */
    val unread: Boolean = false,
    /** The bots of a group chat. */
    val faces: List<RoomFace> = emptyList(),
)

/**
 * What a list row is: the bot's standing chat, a chat started in an app, a messaging thread, a cron job's
 * run, or a bot group chat (a gateway room, opened by [RoomController], not `session.resume`).
 */
enum class ChatKind { BOT, CHAT, MESSAGING, CRON, ROOM }

/** A bot: a Hermes profile the server serves. [own] is the server's launch profile, which calls reach without naming it. */
data class ProfileRow(
    val name: String,
    val title: String,
    val own: Boolean = false,
    val hasAvatar: Boolean = true,
    /** The bot's one standing chat ("Bot Chat"), which the server keeps out of the recent chats. */
    val chat: ChatRow? = null,
)

/** Who a row is from. A [NOTICE] is from Hermes itself, though the server may keep it in the user's place. */
enum class HistoryRole { USER, ASSISTANT, NOTICE }

/** One row of a chat's earlier transcript, with the server's own time for it (epoch milliseconds). */
data class HistoryRow(
    val role: HistoryRole,
    val text: String,
    val at: Long? = null,
    /** What a notice is about, as the server calls it. */
    val kind: String? = null,
    /** What the bot did in the turn these were its last words of. */
    val work: BotWork = BotWork(),
)

/** The assistant socket. Each attempt runs under its own generation; older callbacks are dropped. */
sealed interface AssistantLink {
    data object Idle : AssistantLink
    data class Minting(val attempt: Int) : AssistantLink
    data class Connecting(val attempt: Int) : AssistantLink
    data class Attaching(val attempt: Int) : AssistantLink
    data object Ready : AssistantLink
    data class Backoff(val attempt: Int) : AssistantLink
    /** The gateway refused the sign-in; the main app must sign in again. */
    data object SignedOut : AssistantLink
    /** The server has no gateway: not an official Webapp server. */
    data object Unsupported : AssistantLink
}

enum class TurnStatus {
    /** Waiting for a session or a socket. */
    QUEUED,
    /** `prompt.submit` sent, no receipt yet. */
    SENDING,
    /** The socket dropped before a receipt: the server may or may not have it. Never resent blindly. */
    UNKNOWN,
    ACCEPTED,
    STREAMING,
    /** An instruction on its way into the answer another turn is getting. */
    STEERING,
    DONE,
    FAILED,
    STOPPED;

    val active: Boolean get() = this == SENDING || this == UNKNOWN || this == ACCEPTED || this == STREAMING

    /** The answer is over: done, failed, or stopped. Its completion time is final. */
    val finished: Boolean get() = this == DONE || this == FAILED || this == STOPPED
}

data class AssistantTurn(
    /** Also the `submission_id`, so a resend after a lost receipt is the same admission. */
    val id: String,
    val mode: AssistantMode,
    /** What the user typed, shown in the bubble. */
    val question: String,
    /** What goes to the server. */
    val prompt: String,
    val status: TurnStatus = TurnStatus.QUEUED,
    val segments: Map<Int, String> = emptyMap(),
    /** What the bot does for this answer beside writing it. */
    val work: BotWork = BotWork(),
    /** Out-of-order delta chunks waiting for an earlier offset in the same segment. */
    val pendingChunks: Map<Int, Map<Int, String>> = emptyMap(),
    /** The last event of the chat's stream that is in [segments]; what came later can be asked for again. */
    val cursor: ReplayCursor? = null,
    /** Sent while another answer runs, to go into it instead of waiting for its end. */
    val steer: Boolean = false,
    /** The answer goes on in the next turn, whose question was an instruction for it. */
    val continued: Boolean = false,
    /** How much of each segment belongs to the turn this one continues: the server counts the segments on. */
    val skip: Map<Int, Int> = emptyMap(),
    /** The server's final text; it replaces the streamed segments. */
    val final: String? = null,
    val error: String? = null,
    /** Photo ids, in order; their bytes stay in the controller, outside the state. */
    val images: List<String> = emptyList(),
    /** What the server returned for each uploaded photo of [images]. */
    val attached: Map<String, ImageAttachment> = emptyMap(),
    /** What a chat this turn creates runs with. */
    val setup: ChatSetup = ChatSetup(),
    /**
     * A slash command still to be resolved by the server (`command.dispatch`); false once it became a
     * prompt to send, or for an ordinary question.
     */
    val command: Boolean = false,
    /**
     * How the question reached Hermes (`voice-live` for a call). Sent with the prompt so the server can
     * answer for speaking instead of reading.
     */
    val surface: String? = null,
    /** When the question went to the server, in epoch milliseconds; null while it still waits in line. */
    val askedAt: Long? = null,
    /** When the answer finished (done, failed or stopped), in epoch milliseconds; null while it runs. */
    val answeredAt: Long? = null,
) {
    val answer: String get() = final ?: segments.toSortedMap().values.joinToString("\n\n")
}

/** An uploaded photo: the server path `prompt.submit` names, and its type when a canonical server gave one. */
data class ImageAttachment(val path: String?, val mime: String?, /** How a question names it, for a file that is no photo. */ val ref: String? = null)

/** A call the panel is waiting on, by request id. */
sealed interface PendingCall {
    data object Capabilities : PendingCall
    data object Create : PendingCall
    data object Resume : PendingCall
    /** What the stream had while the phone was away, for the answer of [turnId]. */
    data class Replay(val turnId: String) : PendingCall
    data class Submit(val turnId: String, val identity: Boolean) : PendingCall
    data class Attach(val turnId: String, val imageId: String) : PendingCall
    data object Interrupt : PendingCall
    /** The instruction of [turnId] was given to the running answer. */
    data class Steer(val turnId: String) : PendingCall
    data object Profiles : PendingCall
    /** `profiles.describe`: SOUL.md 읽기 전용 조회. */
    data class Soul(val profile: String?) : PendingCall
    data class Avatar(val profile: String) : PendingCall
    data class Catalog(val profile: String?) : PendingCall
    /** `command.dispatch` for a slash turn; [hops] counts alias redirects. */
    data class Dispatch(val turnId: String, val name: String, val hops: Int = 0) : PendingCall
    /** `slash.exec` for a built-in the dispatcher does not run itself. */
    data class SlashExec(val turnId: String) : PendingCall
}

/** One row of the slash menu: `/name`, what it does, and the group it is listed under. */
data class SlashItem(val name: String, val description: String, val group: String)

/** The slash menu of one profile; [items] is null until it was read. */
data class SlashCatalog(
    val profile: String? = null,
    val items: List<SlashItem>? = null,
    val loading: Boolean = false,
    val due: Boolean = false,
    /** The last read failed; opening the menu again reads again. */
    val failed: Boolean = false,
)

data class AssistantState(
    val gen: Int = 0,
    val link: AssistantLink = AssistantLink.Idle,
    val authority: Boolean = false,
    val nextId: Int = 1,
    /** The live id events carry; null until created, and again after a reconnect until resumed. */
    val runtimeId: String? = null,
    /** The durable chat id; survives reconnects. */
    val storedId: String? = null,
    /** The chat's running answer as the server numbers it, by live id. */
    val run: Pair<String, Int>? = null,
    /** Stop was asked before the server had numbered the run; it goes out once it has. */
    val stopDue: Boolean = false,
    val calls: Map<Int, PendingCall> = emptyMap(),
    val turns: List<AssistantTurn> = emptyList(),
    /** Approvals and questions the server is waiting on in this chat. */
    val requests: List<GatewayEvent.PromptRequest> = emptyList(),
    /** Chunks of the running answer that wait for the part before them ([PendingCall.Replay]). */
    val held: List<AssistantFrame.Streamed> = emptyList(),
    /** The panel is on screen. */
    val shown: Boolean = false,
    /** Bumped each time the panel goes idle off screen; only the latest linger timer may close the socket. */
    val lingerToken: Int = 0,
    /** The socket stays open a little after the panel closes, so reopening it is instant. */
    val lingering: Boolean = false,
    /** The opened chat's transcript from before this screen's own turns. */
    val history: List<HistoryRow> = emptyList(),
    /** An earlier chat was picked and its transcript has not arrived. */
    val opening: Boolean = false,
    val title: String? = null,
    val profiles: List<ProfileRow> = emptyList(),
    /** The bot whose chats are shown and whose chat is open; null is the server's own profile. */
    val profile: String? = null,
    val profilesDue: Boolean = false,
    /** SOUL.md 본문, 프로필 이름별. 앱은 화면에 절대 그리지 않는다. */
    val souls: Map<String, String> = emptyMap(),
    /** What each of those bots is for, in the words of its page. */
    val roles: Map<String, String> = emptyMap(),
    /** 조회가 예약된 프로필: null이면 예약 없음, ""는 서버의 기본 프로필. */
    val soulDue: String? = null,
    /** The list id the open chat was picked by; the server may answer with another durable id. */
    val openedId: String? = null,
    val slash: SlashCatalog = SlashCatalog(),
) {
    /** The selected bot's row, or the server's own. */
    val bot: ProfileRow? get() = profiles.firstOrNull { it.name == profile } ?: profiles.firstOrNull { it.own }


    val activeTurn: AssistantTurn? get() = turns.lastOrNull { it.status.active }

    /** The number of the running answer; null while none runs or the server has not said. */
    val generation: Int? get() = run?.takeIf { it.first == runtimeId }?.second

    /** The running answer can be named to the server: it has its number, or it began on a server that gives none. */
    val runKnown: Boolean get() = !authority || generation != null || activeTurn?.status == TurnStatus.STREAMING

    /** An answer is being written that takes instructions. One asked for in a call answers to the call. */
    val steerable: Boolean get() = activeTurn?.let { it.surface == null && it.status != TurnStatus.UNKNOWN } == true

    /** The socket is wanted while the panel is shown or a turn still runs. */
    val wanted: Boolean get() = shown || profilesDue || soulDue != null || opening || busy

    /** The open chat or what its bot is told about itself is still on its way. */
    val reading: Boolean get() = opening || soulDue != null || calls.values.any { it is PendingCall.Soul }

    val busy: Boolean get() = turns.any { it.status.active || it.status == TurnStatus.QUEUED || it.status == TurnStatus.STEERING }

    /**
     * The questions this chat never sent, newest last, so leaving can hand them back to the field
     * instead of losing them. A question that was handed to the socket is not here: the server's
     * transcript is its record.
     */
    val unsentQuestions: List<String>
        get() = turns.filter { it.status == TurnStatus.QUEUED }.mapNotNull { turn -> turn.question.takeIf { it.isNotBlank() } }
}

sealed interface AssistantInput {
    data class Shown(val shown: Boolean) : AssistantInput
    data class Ask(
        val id: String,
        val mode: AssistantMode,
        val question: String,
        val prompt: String,
        val images: List<String> = emptyList(),
        val setup: ChatSetup = ChatSetup(),
        /** `voice-live` when the question comes from a call; null for typed questions. */
        val surface: String? = null,
        /** While another answer runs: put this into it instead of asking it afterwards. */
        val now: Boolean = false,
    ) : AssistantInput
    data object Stop : AssistantInput
    /** The waiting question [turnId] is to go into the running answer after all. */
    data class Steer(val turnId: String) : AssistantInput
    /**
     * One spoken line of a live call, shown in the conversation as it happens.
     *
     * It is display only: nothing is sent, so a conversation of twenty exchanges does not become twenty
     * turns on the server. The finished call is submitted once, at the end.
     */
    data class VoiceEcho(val id: String, val me: Boolean, val text: String) : AssistantInput
    /** The call's echoed lines are replaced by its one submitted record. */
    data class ClearVoiceEcho(val ids: List<String>) : AssistantInput
    /** SOUL.md를 다시 읽어 온다(서버에서 바뀌었을 수 있으니 통화 시작 때마다). */
    data class RefreshSoul(val profile: String?) : AssistantInput
    /** Asks a failed or stopped question again, as a new turn [newId] in its place. */
    data class Again(val turnId: String, val newId: String) : AssistantInput
    /** Starts a new chat; ignored while a turn runs. */
    data object NewChat : AssistantInput
    /** Opens an earlier chat of [profile] (null: the server's own) with its transcript; ignored while a turn runs unless [leave]. */
    /** [leave] opens it even while a question or an answer is still on its way; the server's copy goes on. */
    data class OpenChat(val storedId: String, val title: String?, val profile: String? = null, val leave: Boolean = false) : AssistantInput
    data object RefreshProfiles : AssistantInput
    /** Starts a new chat with [name] (null: the server's own profile); ignored while a turn runs unless [leave]. */
    data class SelectProfile(val name: String?, val leave: Boolean = false) : AssistantInput
    /** [choice] says how far an allowance goes; without one it is for this once. */
    data class Approve(val rpcId: RpcId, val allow: Boolean, val choice: ApprovalChoice? = null) : AssistantInput
    data class AnswerClarify(val rpcId: RpcId, val answers: Map<String, String>) : AssistantInput
    /** The slash menu opened: its commands are read once per profile. */
    data object LoadSlash : AssistantInput
    /** The user asks to reconnect now. */
    data object Retry : AssistantInput
    data object NetworkChanged : AssistantInput
    /** Another server was chosen: nothing of the one before is shown, asked or answered any more. */
    data object ServerChanged : AssistantInput
    /** The linger after the panel closed is over. */
    data class LingerDue(val token: Int) : AssistantInput

    sealed interface LinkInput : AssistantInput { val gen: Int }
    data class Ticket(override val gen: Int, val result: TicketResult) : LinkInput
    data class Opened(override val gen: Int) : LinkInput
    data class Received(override val gen: Int, val frame: AssistantFrame) : LinkInput
    data class Closed(override val gen: Int) : LinkInput
    data class RetryDue(override val gen: Int) : LinkInput
}

sealed interface AssistantEffect {
    data class Mint(val gen: Int) : AssistantEffect
    data class Dial(val gen: Int, val ticket: String) : AssistantEffect {
        override fun toString() = "Dial(gen=$gen)"
    }
    data class Send(val gen: Int, val frame: String) : AssistantEffect
    /** Uploads photo [imageId] to [sessionId] as call [id]; the shell holds the bytes. */
    data class Attach(val gen: Int, val id: Int, val imageId: String, val sessionId: String) : AssistantEffect
    data class Close(val gen: Int) : AssistantEffect
    data class RetryAfter(val gen: Int, val delayMs: Long) : AssistantEffect
    data class LingerAfter(val token: Int, val delayMs: Long) : AssistantEffect
    /** A bot's picture arrived, as a data URL; the shell decodes and keeps it. */
    data class Avatar(val profile: String, val data: String) : AssistantEffect
    /** A command answered with text for the input field (`prefill`). */
    data class Prefill(val text: String) : AssistantEffect
}

/**
 * Every assistant decision, pure. Invariants:
 *  - One turn runs at a time; later questions wait as [TurnStatus.QUEUED].
 *  - A question is resent only with its own `submission_id` on a canonical server, which deduplicates
 *    it. On a legacy server a lost receipt leaves the turn [TurnStatus.UNKNOWN] until the transcript
 *    shows what happened.
 *  - Only events of this panel's chat change it.
 *  - Another chat can always be opened: a question the server already has goes on without this screen,
 *    and one that was never sent is [AssistantState.unsentQuestions] for the screen to keep.
 */
object AssistantMachine {
    private const val MAX_ALIAS_HOPS = 3

    private const val MAX_TURNS = 50
    /** How long a ready socket outlives the closed panel. Pings every 15 s keep it alive meanwhile. */
    const val LINGER_MS = 3 * 60 * 1_000L

    fun reduce(state: AssistantState, input: AssistantInput, nowMs: Long = System.currentTimeMillis()): Pair<AssistantState, List<AssistantEffect>> {
        val (applied, effects) = apply(state, input)
        val (connected, linkEffects) = reconcile(applied)
        val (flushed, sends) = flush(connected)
        return stampTimes(state, flushed, nowMs) to (effects + linkEffects + sends)
    }

    /**
     * Stamps a turn's own wall-clock times: [AssistantTurn.askedAt] the moment a queued question goes to
     * the server, and [AssistantTurn.answeredAt] the moment its answer settles. A time is written once
     * and never moved, so a later input (or a reconnect) leaves a settled bubble's label alone.
     */
    private fun stampTimes(before: AssistantState, after: AssistantState, nowMs: Long): AssistantState {
        if (after.turns === before.turns) return after
        val previous = before.turns.associateBy { it.id }
        return after.copy(turns = after.turns.map { turn ->
            val old = previous[turn.id]
            val asked = turn.askedAt ?: when {
                // A turn born already sent (a spoken line, a turn another device started).
                old == null -> nowMs.takeIf { turn.status != TurnStatus.QUEUED }
                old.status == TurnStatus.QUEUED && turn.status != TurnStatus.QUEUED -> nowMs
                else -> null
            }
            val answered = turn.answeredAt ?: nowMs.takeIf { turn.status.finished && old?.status?.finished != true }
            if (asked == turn.askedAt && answered == turn.answeredAt) turn else turn.copy(askedAt = asked, answeredAt = answered)
        })
    }

    private fun apply(state: AssistantState, input: AssistantInput): Pair<AssistantState, List<AssistantEffect>> = when (input) {
        is AssistantInput.Shown -> {
            val next = state.copy(shown = input.shown)
            val stuck = state.link == AssistantLink.SignedOut || state.link == AssistantLink.Unsupported || state.link is AssistantLink.Backoff
            // Opening the panel tries again at once: the user may have signed in or the network returned.
            if (input.shown && !state.shown && stuck) mint(next, 0) else next to emptyList()
        }
        is AssistantInput.Ask -> {
            val text = input.question.trim()
            if ((text.isEmpty() && input.images.isEmpty()) || state.turns.any { it.id == input.id }) state to emptyList()
            else state.copy(turns = (state.turns + AssistantTurn(input.id, input.mode, text, input.prompt, images = input.images, setup = input.setup,
                command = input.mode == AssistantMode.ASK && input.images.isEmpty() && SlashCommand.parse(text) != null,
                surface = input.surface, steer = input.now && state.steerable))
                .trimFinished()) to emptyList()
        }
        AssistantInput.Stop -> stop(state)
        is AssistantInput.Steer -> state.copy(turns = state.turns.update(input.turnId) { if (it.status == TurnStatus.QUEUED) it.copy(steer = true) else it }) to emptyList()
        is AssistantInput.VoiceEcho -> if (input.text.isBlank()) state to emptyList()
            else state.copy(turns = (state.turns + AssistantTurn(
                id = input.id,
                mode = AssistantMode.ASK,
                question = if (input.me) input.text else "",
                prompt = "",
                status = TurnStatus.DONE,
                final = if (input.me) null else input.text,
            )).trimFinished()) to emptyList()
        is AssistantInput.ClearVoiceEcho -> state.copy(
            turns = state.turns.filterNot { it.id in input.ids },
        ) to emptyList()
        is AssistantInput.Again -> {
            val old = state.turns.firstOrNull { it.id == input.turnId && (it.status == TurnStatus.FAILED || it.status == TurnStatus.STOPPED) }
            if (old == null || state.turns.any { it.id == input.newId }) state to emptyList()
            else {
                // A slash command is resolved by the server again, not sent as text.
                val command = old.mode == AssistantMode.ASK && old.images.isEmpty() && SlashCommand.parse(old.question) != null
                state.copy(turns = state.turns - old + AssistantTurn(input.newId, old.mode, old.question, if (command) old.question else FileRefs.strip(old.prompt),
                    images = old.images, setup = old.setup, command = command)) to emptyList()
            }
        }
        AssistantInput.NewChat -> if (state.busy) state to emptyList()
            // The answer to a chat still being opened would put that chat in the new one's place.
            else state.copy(runtimeId = null, storedId = null, turns = emptyList(), requests = emptyList(),
                history = emptyList(), opening = false, title = null, openedId = null,
                calls = state.calls.filterValues { it != PendingCall.Resume && it != PendingCall.Create }) to emptyList()
        AssistantInput.RefreshProfiles -> state.copy(profilesDue = true) to emptyList()
        // The server's own bot is asked about by its name, which the list of bots gives.
        is AssistantInput.RefreshSoul -> state.copy(soulDue = input.profile ?: "", profilesDue = state.profilesDue || (input.profile == null && state.profiles.isEmpty() &&
            state.calls.values.none { it == PendingCall.Profiles })) to emptyList()
        is AssistantInput.SelectProfile -> if (state.busy && !input.leave) state to emptyList()
            else state.copy(profile = input.name?.takeIf { it.isNotBlank() }, runtimeId = null, storedId = null, turns = emptyList(),
                requests = emptyList(), history = emptyList(), opening = false, title = null, openedId = null,
                calls = state.calls.filterValues { it != PendingCall.Resume && it != PendingCall.Create }) to emptyList()
        is AssistantInput.OpenChat -> when {
            (state.busy && !input.leave) || input.storedId.isBlank() -> state to emptyList()
            // The chat already on screen: its transcript and this screen's turns stay as they are.
            input.storedId == state.openedId && (state.runtimeId != null || state.opening) -> state to emptyList()
            else -> state.copy(runtimeId = null, storedId = input.storedId, openedId = input.storedId, turns = emptyList(), requests = emptyList(),
                profile = input.profile?.takeIf { it.isNotBlank() },
                history = emptyList(), opening = true, title = input.title,
                calls = state.calls.filterValues { it != PendingCall.Resume && it != PendingCall.Create }) to emptyList()
        }
        is AssistantInput.Approve -> approve(state, input)
        is AssistantInput.AnswerClarify -> answerClarify(state, input)
        AssistantInput.LoadSlash -> {
            val slash = state.slash
            val fresh = slash.profile == state.profile && (slash.items != null || slash.loading)
            if (fresh) state to emptyList() else state.copy(slash = SlashCatalog(state.profile, due = true)) to emptyList()
        }
        AssistantInput.Retry -> when (state.link) {
            is AssistantLink.Backoff, AssistantLink.SignedOut, AssistantLink.Unsupported -> mint(state, 0)
            // The socket is fine but the chat could not be opened on it: once more.
            else -> state.copy(opening = state.opening || (state.runtimeId == null && state.storedId != null)) to emptyList()
        }
        AssistantInput.ServerChanged -> AssistantState(gen = state.gen + 1, nextId = state.nextId, shown = state.shown, lingerToken = state.lingerToken + 1,
            profilesDue = state.shown) to listOf(AssistantEffect.Close(state.gen))
        AssistantInput.NetworkChanged -> when (val link = state.link) {
            AssistantLink.Idle, AssistantLink.SignedOut, AssistantLink.Unsupported -> state to emptyList()
            is AssistantLink.Backoff -> mint(state, link.attempt)
            else -> dropped(state).let { (next, _) -> mint(next, 0).let { (minted, effects) -> minted to listOf(AssistantEffect.Close(state.gen)) + effects } }
        }
        is AssistantInput.LingerDue ->
            if (input.token == state.lingerToken && state.lingering && !state.wanted) close(state) else state to emptyList()
        is AssistantInput.LinkInput -> if (input.gen != state.gen) state to emptyList() else link(state, input)
    }

    /**
     * Connects while wanted. Once the panel is gone and nothing runs, a ready socket lingers for
     * [LINGER_MS] so reopening is instant; an attempt still connecting finishes and then lingers; a
     * backoff stops at once.
     */
    private fun reconcile(state: AssistantState): Pair<AssistantState, List<AssistantEffect>> {
        if (state.wanted) {
            val awake = if (state.lingering) state.copy(lingering = false, lingerToken = state.lingerToken + 1) else state
            return if (awake.link == AssistantLink.Idle) mint(awake, 0) else awake to emptyList()
        }
        return when (state.link) {
            AssistantLink.Ready -> if (state.lingering) state to emptyList() else {
                val token = state.lingerToken + 1
                state.copy(lingering = true, lingerToken = token) to listOf(AssistantEffect.LingerAfter(token, LINGER_MS))
            }
            is AssistantLink.Backoff,
            is AssistantLink.Minting,
            is AssistantLink.Connecting,
            is AssistantLink.Attaching -> close(state)
            else -> state to emptyList()
        }
    }

    private fun close(state: AssistantState): Pair<AssistantState, List<AssistantEffect>> =
        dropped(state).first.copy(gen = state.gen + 1, link = AssistantLink.Idle, lingering = false) to listOf(AssistantEffect.Close(state.gen))

    /** Creates the chat, then submits the oldest queued question when nothing else runs. */
    private fun flush(state: AssistantState): Pair<AssistantState, List<AssistantEffect>> {
        if (state.link != AssistantLink.Ready) return state to emptyList()
        if (state.profilesDue) {
            val id = state.nextId
            return flush(state.copy(profilesDue = false, nextId = id + 1, calls = state.calls + (id to PendingCall.Profiles))).let { (flushed, sends) ->
                flushed to (listOf(AssistantEffect.Send(state.gen, AssistantProtocol.listProfiles(id))) + sends)
            }
        }
        // SOUL.md: 읽기 전용. 기본 프로필은 이름이 필요해서 목록에서 찾아 쓴다.
        val soulDue = state.soulDue
        if (soulDue != null) {
            val profile = soulDue.takeIf { it.isNotEmpty() }
            val name = profile ?: state.profiles.firstOrNull { it.own }?.name
            if (!name.isNullOrBlank()) {
                val id = state.nextId
                return flush(
                    state.copy(soulDue = null, nextId = id + 1, calls = state.calls + (id to PendingCall.Soul(profile))),
                ).let { (flushed, sends) ->
                    flushed to (listOf(AssistantEffect.Send(state.gen, AssistantProtocol.describeProfile(id, profile, name))) + sends)
                }
            }
            // The name is on its way; without it there is nobody to ask about. Nothing else waits for this.
            if (state.calls.values.none { it == PendingCall.Profiles }) return flush(state.copy(soulDue = null))
        }
        if (state.slash.due) {
            val id = state.nextId
            val slash = state.slash.copy(due = false, loading = true)
            return flush(state.copy(slash = slash, nextId = id + 1, calls = state.calls + (id to PendingCall.Catalog(slash.profile)))).let { (flushed, sends) ->
                flushed to (listOf(AssistantEffect.Send(state.gen, AssistantProtocol.commandsCatalog(id, state.runtimeId, state.profile))) + sends)
            }
        }
        if (state.calls.values.any { it == PendingCall.Create || it == PendingCall.Resume }) return state to emptyList()
        // A chat picked from the list on a socket that is already up: attach to it now.
        if (state.opening && state.runtimeId == null) {
            val stored = state.storedId ?: return state.copy(opening = false) to emptyList()
            val id = state.nextId
            return state.copy(nextId = id + 1, calls = state.calls + (id to PendingCall.Resume)) to
                listOf(AssistantEffect.Send(state.gen, AssistantProtocol.resume(id, state.authority, stored, state.profile)))
        }
        if (state.stopDue) {
            if (state.activeTurn == null) return flush(state.copy(stopDue = false))
            if (state.runtimeId != null && state.runKnown) return interrupt(state, state.runtimeId)
        }
        // An instruction goes straight into the running answer; once that is over it is a question like any other.
        val wish = state.turns.firstOrNull { it.status == TurnStatus.QUEUED && it.steer && !it.command && it.images.isEmpty() }
        if (wish != null && state.runtimeId != null && state.steerable && state.runKnown) {
            val id = state.nextId
            return flush(state.copy(nextId = id + 1, calls = state.calls + (id to PendingCall.Steer(wish.id)),
                turns = state.turns.update(wish.id) { it.copy(status = TurnStatus.STEERING) })).let { (flushed, sends) ->
                flushed to (listOf(AssistantEffect.Send(state.gen, AssistantProtocol.redirect(id, state.runtimeId, wish.prompt, state.profile, state.generation.takeIf { state.authority }))) + sends)
            }
        }
        val queued = state.turns.firstOrNull { it.status == TurnStatus.QUEUED } ?: return state to emptyList()
        if (state.runtimeId == null) {
            // The chat could not be opened the last time. A question is a reason to try again; if that fails too, it fails with it.
            if (state.storedId != null) return flush(state.copy(opening = true))
            val id = state.nextId
            return state.copy(nextId = id + 1, calls = state.calls + (id to PendingCall.Create)) to
                listOf(AssistantEffect.Send(state.gen, AssistantProtocol.create(id, state.authority, "assistant-${queued.id}", queued.setup, state.profile)))
        }
        if (state.activeTurn != null) return state to emptyList()
        if (queued.command) {
            val parsed = SlashCommand.parse(queued.question) ?: return submit(state, queued.copy(command = false), identity = state.authority)
            return dispatch(state, queued.id, parsed.name, parsed.arg, hops = 0)
        }
        val uploading = state.calls.values.filterIsInstance<PendingCall.Attach>().filter { it.turnId == queued.id }.map { it.imageId }
        val missing = queued.images.filter { it !in queued.attached && it !in uploading }
        if (missing.isNotEmpty()) {
            val ids = missing.indices.map { state.nextId + it }
            return state.copy(
                nextId = state.nextId + missing.size,
                calls = state.calls + ids.zip(missing) { id, image -> id to PendingCall.Attach(queued.id, image) },
            ) to ids.zip(missing) { id, image -> AssistantEffect.Attach(state.gen, id, image, state.runtimeId) }
        }
        if (uploading.isNotEmpty()) return state to emptyList()
        return submit(state, queued, identity = state.authority)
    }

    private fun dispatch(state: AssistantState, turnId: String, name: String, arg: String, hops: Int): Pair<AssistantState, List<AssistantEffect>> {
        val sessionId = state.runtimeId ?: return state to emptyList()
        val id = state.nextId
        return state.copy(
            nextId = id + 1,
            calls = state.calls + (id to PendingCall.Dispatch(turnId, name, hops)),
            turns = state.turns.update(turnId) { it.copy(status = TurnStatus.SENDING, error = null) },
        ) to listOf(AssistantEffect.Send(state.gen, AssistantProtocol.commandDispatch(id, sessionId, name, arg, state.profile)))
    }

    /** What the server made of a slash command: output to show, a prompt to send, or text for the field. */
    private fun dispatched(state: AssistantState, call: PendingCall.Dispatch, frame: AssistantFrame.Reply): Pair<AssistantState, List<AssistantEffect>> {
        val turn = state.turns.firstOrNull { it.id == call.turnId } ?: return state to emptyList()
        fun done(text: String) = state.copy(turns = state.turns.update(turn.id) { it.copy(status = TurnStatus.DONE, final = text, command = false) }) to
            emptyList<AssistantEffect>()
        fun failed(text: String) = state.copy(turns = state.turns.update(turn.id) { it.copy(status = TurnStatus.FAILED, error = text, command = false) }) to
            emptyList<AssistantEffect>()
        if (frame.errorCode == AssistantProtocol.NOT_DISPATCHABLE) {
            // A built-in the dispatcher leaves to the slash runner.
            val sessionId = state.runtimeId ?: return failed("연결이 끊겼어요")
            val id = state.nextId
            return state.copy(nextId = id + 1, calls = state.calls + (id to PendingCall.SlashExec(turn.id))) to
                listOf(AssistantEffect.Send(state.gen, AssistantProtocol.slashExec(id, sessionId, turn.question, state.profile)))
        }
        if (!frame.ok) return failed(frame.errorMessage ?: "명령을 실행하지 못했어요")
        val result = frame.result ?: return done("완료했어요")
        val message = (result.opt("message") as? String)?.trim().orEmpty()
        return when (result.opt("type") as? String) {
            "exec", "plugin" -> done((result.opt("output") as? String)?.takeIf { it.isNotBlank() } ?: "(출력 없음)")
            "alias" -> {
                val target = (result.opt("target") as? String)?.trim()?.removePrefix("/")?.substringBefore(' ')
                if (target.isNullOrEmpty() || call.hops >= MAX_ALIAS_HOPS) failed("명령을 찾지 못했어요")
                else dispatch(state, turn.id, target, SlashCommand.parse(turn.question)?.arg.orEmpty(), call.hops + 1)
            }
            "prefill" -> if (message.isEmpty()) done("완료했어요")
                else state.copy(turns = state.turns.filterNot { it.id == turn.id }) to listOf(AssistantEffect.Prefill(message))
            else -> if (message.isEmpty()) done((result.opt("output") as? String)?.takeIf { it.isNotBlank() } ?: "완료했어요")
                // A skill or send directive: its message is the prompt; the bubble keeps what was typed.
                else submit(state, turn.copy(command = false, prompt = message), identity = state.authority)
        }
    }

    private fun submit(state: AssistantState, turn: AssistantTurn, identity: Boolean): Pair<AssistantState, List<AssistantEffect>> {
        val sessionId = state.runtimeId ?: return state to emptyList()
        val id = state.nextId
        // Kept with the question: after a reconnect the transcript is searched for exactly this text.
        val prompt = FileRefs.add(turn.prompt, turn.images.mapNotNull { turn.attached[it]?.ref })
        return state.copy(
            nextId = id + 1,
            calls = state.calls + (id to PendingCall.Submit(turn.id, identity)),
            turns = state.turns.update(turn.id) { it.copy(status = TurnStatus.SENDING, error = null, prompt = prompt, command = turn.command) },
        ) to listOf(AssistantEffect.Send(state.gen, AssistantProtocol.submit(id, sessionId, prompt, turn.id.takeIf { identity },
            turn.images.mapNotNull { turn.attached[it] }, state.profile, turn.surface)))
    }

    private fun stop(state: AssistantState): Pair<AssistantState, List<AssistantEffect>> {
        // A question that may not have arrived is given up too; it would otherwise hold the chat.
        val queued = state.turns.map {
            when (it.status) {
                TurnStatus.QUEUED -> it.copy(status = TurnStatus.STOPPED)
                TurnStatus.UNKNOWN -> it.copy(status = TurnStatus.FAILED, error = "보냈는지 확인하지 못했어요")
                TurnStatus.STEERING -> it.copy(status = TurnStatus.STOPPED)
                else -> it
            }
        }
        val sessionId = state.runtimeId
        if (state.activeTurn == null || sessionId == null || state.link != AssistantLink.Ready) return state.copy(turns = queued) to emptyList()
        // The question is accepted but its run has no number yet: a stop without one is refused, so it waits for it.
        if (!state.runKnown) return state.copy(turns = queued, stopDue = true) to emptyList()
        return interrupt(state.copy(turns = queued), sessionId)
    }

    private fun interrupt(state: AssistantState, sessionId: String): Pair<AssistantState, List<AssistantEffect>> {
        val id = state.nextId
        return state.copy(stopDue = false, nextId = id + 1, calls = state.calls + (id to PendingCall.Interrupt)) to
            listOf(AssistantEffect.Send(state.gen, AssistantProtocol.interrupt(id, sessionId, state.profile, state.generation.takeIf { state.authority })))
    }

    private fun approve(state: AssistantState, input: AssistantInput.Approve): Pair<AssistantState, List<AssistantEffect>> {
        val request = state.requests.firstOrNull { it.rpcId == input.rpcId } as? GatewayEvent.ApprovalRequested ?: return state to emptyList()
        if (state.link != AssistantLink.Ready) return state to emptyList()
        val frame = AssistantProtocol.approval(request, input.allow, input.choice, state.profile) ?: return state to emptyList()
        return state.copy(requests = state.requests - request) to listOf(AssistantEffect.Send(state.gen, frame))
    }

    private fun answerClarify(state: AssistantState, input: AssistantInput.AnswerClarify): Pair<AssistantState, List<AssistantEffect>> {
        val request = state.requests.firstOrNull { it.rpcId == input.rpcId } as? GatewayEvent.ClarifyRequested ?: return state to emptyList()
        if (state.link != AssistantLink.Ready) return state to emptyList()
        val frame = AssistantProtocol.clarifyAnswer(request, input.answers, state.profile) ?: return state to emptyList()
        return state.copy(requests = state.requests - request) to listOf(AssistantEffect.Send(state.gen, frame))
    }

    private fun link(state: AssistantState, input: AssistantInput.LinkInput): Pair<AssistantState, List<AssistantEffect>> {
        val link = state.link
        return when (input) {
            is AssistantInput.Ticket -> if (link !is AssistantLink.Minting) state to emptyList() else when {
                input.result.signedOut -> state.copy(link = AssistantLink.SignedOut) to emptyList()
                input.result.unsupported -> state.copy(link = AssistantLink.Unsupported) to emptyList()
                input.result.ticket != null -> state.copy(link = AssistantLink.Connecting(link.attempt)) to
                    listOf(AssistantEffect.Dial(state.gen, input.result.ticket))
                else -> backoff(state, link.attempt)
            }
            is AssistantInput.Opened -> if (link !is AssistantLink.Connecting) state to emptyList()
                else state.copy(link = AssistantLink.Attaching(link.attempt)) to emptyList()
            is AssistantInput.Closed -> when (link) {
                is AssistantLink.Connecting -> backoff(state, link.attempt)
                is AssistantLink.Attaching -> backoff(state, link.attempt)
                AssistantLink.Ready -> backoff(dropped(state).first, 0)
                else -> state to emptyList()
            }
            is AssistantInput.RetryDue -> if (link is AssistantLink.Backoff) mint(state, link.attempt + 1) else state to emptyList()
            is AssistantInput.Received -> received(state, input.frame)
        }
    }

    /** Keeps the number of the run that [frame] is about. */
    private fun numbered(state: AssistantState, frame: AssistantFrame): AssistantState = when (frame) {
        is AssistantFrame.Started -> frame.generation?.let { state.copy(run = frame.sessionId to it) } ?: state
        is AssistantFrame.Delta -> frame.generation?.let { state.copy(run = frame.sessionId to it) } ?: state
        is AssistantFrame.Completed -> if (state.run?.first == frame.sessionId) state.copy(run = null) else state
        else -> state
    }

    private fun received(before: AssistantState, frame: AssistantFrame): Pair<AssistantState, List<AssistantEffect>> {
        val state = numbered(before, frame)
        if (frame is AssistantFrame.Ready) {
            if (state.link !is AssistantLink.Attaching) return state to emptyList()
            val capsId = state.nextId
            var next = state.copy(link = AssistantLink.Ready, authority = frame.authority, nextId = capsId + 1,
                calls = mapOf(capsId to PendingCall.Capabilities))
            val sends = mutableListOf<AssistantEffect>(AssistantEffect.Send(state.gen, AssistantProtocol.capabilities(capsId)))
            val stored = state.storedId
            if (stored != null) {
                val id = next.nextId
                next = next.copy(nextId = id + 1, calls = next.calls + (id to PendingCall.Resume))
                sends += AssistantEffect.Send(state.gen, AssistantProtocol.resume(id, frame.authority, stored, state.profile))
            }
            return next to sends
        }
        if (state.link != AssistantLink.Ready) return state to emptyList()
        return when (frame) {
            is AssistantFrame.Reply -> reply(state, frame)
            is AssistantFrame.WindowRequest -> state to listOf(AssistantEffect.Send(state.gen, AssistantProtocol.notShown(frame.rpcId)))
            is AssistantFrame.Started -> ours(watching(state, frame.sessionId, frame.asked), frame.sessionId) { turn -> turn.copy(status = TurnStatus.STREAMING, cursor = frame.at ?: turn.cursor) }
            // While the missed part is on its way, what comes after it waits: put in now, it would leave a hole.
            is AssistantFrame.Streamed -> if (frame.sessionId == state.runtimeId && state.calls.values.any { it is PendingCall.Replay && it.turnId == state.activeTurn?.id }) state.copy(held = state.held + frame) to emptyList()
                else ours(state, frame.sessionId) { it.taking(frame) }
            is AssistantFrame.Gap -> resume(state, frame.sessionId)
            is AssistantFrame.Completed -> ours(if (frame.sessionId == state.runtimeId) state.caughtUp(null) else state, frame.sessionId) { turn ->
                val status = when (frame.outcome) {
                    TurnOutcome.COMPLETE -> TurnStatus.DONE
                    TurnOutcome.ERROR -> TurnStatus.FAILED
                    TurnOutcome.INTERRUPTED -> TurnStatus.STOPPED
                }
                turn.copy(status = status, final = frame.text?.takeIf { it.isNotBlank() } ?: turn.final,
                    error = frame.error.takeIf { status == TurnStatus.FAILED },
                    // The stream is over: chunks still waiting for a lost one are its tail, not text to
                    // keep holding. Without this a completed answer can stay frozen on a prefix.
                    segments = releasePendingChunks(turn.segments, turn.pendingChunks),
                    pendingChunks = emptyMap(), work = turn.work.ended())
            }.let { (next, effects) -> (if (frame.sessionId == state.runtimeId) next.copy(requests = emptyList()) else next) to effects }
            is AssistantFrame.Request -> if (frame.request.sessionId != state.runtimeId || state.requests.any { it.rpcId == frame.request.rpcId }) state to emptyList()
                else state.copy(requests = state.requests + frame.request) to emptyList()
            is AssistantFrame.Withdrawn -> if (frame.sessionId != state.runtimeId) state to emptyList()
                else state.copy(requests = state.requests.filterNot { request ->
                    request.rpcId == frame.rpcId || (frame.requestIds != null && request is GatewayEvent.ApprovalRequested &&
                        (frame.requestIds.isEmpty() || request.requestId in frame.requestIds))
                }) to emptyList()
            is AssistantFrame.Ready, is AssistantFrame.GroupsChanged -> state to emptyList()
        }
    }

    private fun reply(state: AssistantState, frame: AssistantFrame.Reply): Pair<AssistantState, List<AssistantEffect>> {
        val call = state.calls[frame.id] ?: return state to emptyList()
        val base = state.copy(calls = state.calls - frame.id)
        return when (call) {
            PendingCall.Capabilities, PendingCall.Interrupt -> base to emptyList()
            is PendingCall.Catalog -> {
                if (base.slash.profile != call.profile) base to emptyList()
                else {
                    val items = frame.result?.takeIf { frame.ok }?.let(AssistantProtocol::slashCatalog)
                    base.copy(slash = base.slash.copy(loading = false, items = items ?: base.slash.items, failed = items == null)) to emptyList()
                }
            }
            is PendingCall.Dispatch -> dispatched(base, call, frame)
            is PendingCall.SlashExec -> base.copy(turns = base.turns.update(call.turnId) {
                if (frame.ok) it.copy(status = TurnStatus.DONE, command = false, final = (frame.result?.opt("output") as? String)?.takeIf { o -> o.isNotBlank() } ?: "(출력 없음)")
                else it.copy(status = TurnStatus.FAILED, command = false, error = frame.errorMessage ?: "명령을 실행하지 못했어요")
            }) to emptyList()
            PendingCall.Profiles -> {
                val rows = frame.profiles?.takeIf { frame.ok } ?: return base to emptyList()
                // A selected bot the server no longer serves falls back to the server's own profile.
                val kept = base.copy(profiles = rows, profile = base.profile?.takeIf { name -> rows.any { it.name == name } })
                val wanted = rows.filter { it.hasAvatar }
                val ids = wanted.indices.map { kept.nextId + it }
                kept.copy(nextId = kept.nextId + wanted.size, calls = kept.calls + ids.zip(wanted) { id, row -> id to PendingCall.Avatar(row.name) }) to
                    ids.zip(wanted) { id, row -> AssistantEffect.Send(state.gen, AssistantProtocol.avatar(id, row.name)) }
            }
            is PendingCall.Avatar -> base to listOfNotNull(frame.asset?.let { AssistantEffect.Avatar(call.profile, it) })
            is PendingCall.Soul -> if (frame.ok && frame.soul != null) {
                val bot = call.profile ?: ""
                base.copy(souls = base.souls + (bot to frame.soul), roles = base.roles + (bot to frame.role.orEmpty())) to emptyList()
            } else {
                base to emptyList()
            }
            PendingCall.Create -> if (frame.ok && frame.sessionId != null) base.copy(runtimeId = frame.sessionId, storedId = frame.storedId) to emptyList()
                else base.copy(turns = base.turns.map {
                    if (it.status == TurnStatus.QUEUED) it.copy(status = TurnStatus.FAILED, error = frame.errorMessage ?: "새 대화를 만들지 못했어요") else it
                }) to emptyList()
            PendingCall.Resume -> resumed(base, frame)
            is PendingCall.Replay -> (if (base.activeTurn?.id != call.turnId) base.copy(held = emptyList())
                else base.caughtUp(AssistantProtocol.replay(frame.result.takeIf { frame.ok }))) to emptyList()
            is PendingCall.Steer -> {
                val turn = base.turns.firstOrNull { it.id == call.turnId && it.status == TurnStatus.STEERING } ?: return base to emptyList()
                when {
                    AssistantProtocol.redirected(frame) -> joined(base, turn)
                    // "그만" said to a voice chat of the server: it ended that chat and reached no answer.
                    frame.result?.opt("voice_stopped") == true -> base.copy(turns = base.turns.update(turn.id) { it.copy(status = TurnStatus.STOPPED) })
                    // The answer was just over, or this server cannot do it: it is asked as the next question.
                    else -> base.copy(turns = base.turns.update(turn.id) { it.copy(status = TurnStatus.QUEUED, steer = false) })
                } to emptyList()
            }
            is PendingCall.Attach -> base.copy(turns = base.turns.update(call.turnId) { turn ->
                if (turn.status != TurnStatus.QUEUED) turn
                else if (frame.ok && frame.attached != false) turn.copy(attached = turn.attached + (call.imageId to ImageAttachment(frame.path, frame.mime, (frame.result?.opt("ref_text") as? String)?.takeIf { it.isNotBlank() })))
                else turn.copy(status = TurnStatus.FAILED, error = frame.errorMessage ?: "사진을 올리지 못했어요")
            }) to emptyList()
            is PendingCall.Submit -> {
                val turn = base.turns.firstOrNull { it.id == call.turnId } ?: return base to emptyList()
                when {
                    frame.ok -> base.copy(run = frame.generation?.let { number -> base.runtimeId?.let { it to number } } ?: base.run, turns = base.turns.update(turn.id) {
                        if (it.status == TurnStatus.SENDING) it.copy(status = TurnStatus.ACCEPTED) else it
                    }) to emptyList()
                    call.identity && frame.errorCode in AssistantProtocol.PRE_ADMISSION_CODES -> submit(base, turn, identity = false)
                    else -> base.copy(turns = base.turns.update(turn.id) {
                        it.copy(status = TurnStatus.FAILED, error = frame.errorMessage ?: "보내지 못했어요")
                    }) to emptyList()
                }
            }
        }
    }

    /** True only when the server explicitly reports that the stored session no longer exists. */
    private fun isSessionNotFound(frame: AssistantFrame.Reply): Boolean {
        if (frame.errorCode == 4004 || frame.errorCode == 404) return true
        val msg = frame.errorMessage?.lowercase().orEmpty()
        return "not found" in msg || "no such session" in msg || "deleted" in msg
    }

    /** After a reconnect: the chat's new runtime id, and how the turn that ran while away ended. */
    private fun resumed(state: AssistantState, frame: AssistantFrame.Reply): Pair<AssistantState, List<AssistantEffect>> {
        if (!frame.ok || frame.sessionId == null) {
            val dropStored = isSessionNotFound(frame)
            return state.copy(
                runtimeId = null,
                storedId = if (dropStored) null else state.storedId,
                opening = false,
                turns = state.turns.map {
                    // What waits goes to a new chat when this one is gone, and is not left waiting when it is not.
                    if (it.status.active || (it.status == TurnStatus.QUEUED && !dropStored)) it.copy(status = TurnStatus.FAILED, error = "대화를 다시 열지 못했어요") else it
                },
            ) to emptyList()
        }
        val attached = state.copy(runtimeId = frame.sessionId, storedId = frame.storedId ?: state.storedId, opening = false,
            // An approval or a question that waits outlives the socket it came on.
            run = frame.generation?.takeIf { frame.running == true }?.let { frame.sessionId to it },
            requests = frame.openRequests?.filter { it.sessionId == frame.sessionId } ?: state.requests)
        // The transcript already holds this screen's own turns after a reconnect, so it is taken only for a
        // chat just opened. A question typed while it opened is not sent yet, so it is not in the transcript.
        val next = if ((state.turns.isNotEmpty() && !state.opening) || frame.history == null) attached
            else attached.copy(history = frame.history).let { if (frame.running == true && it.turns.isEmpty()) watching(it, frame.sessionId) else it }
        val turn = next.activeTurn ?: return next to emptyList()
        val running = frame.running == true
        // The question being answered now is the newest one; the last answer there belongs to the one before it.
        val newest = frame.newestQuestion != null && FileRefs.same(frame.newestQuestion, turn.prompt)
        val questionMatches = frame.lastQuestion == null || FileRefs.same(frame.lastQuestion, turn.prompt) || (running && newest)
        return when {
            turn.status == TurnStatus.UNKNOWN && state.authority && !running -> submit(next, turn, identity = true)
            turn.status == TurnStatus.UNKNOWN && running ->
                if (questionMatches) catchUp(next.copy(turns = next.turns.update(turn.id) { it.copy(status = TurnStatus.STREAMING) }), frame)
                else next.copy(turns = next.turns.update(turn.id) { it.copy(status = TurnStatus.FAILED, error = "다른 기기에서 대화가 진행 중이에요") }) to emptyList()
            turn.status == TurnStatus.UNKNOWN ->
                if (frame.lastQuestion != null && FileRefs.same(frame.lastQuestion, turn.prompt) && frame.lastAnswer != null)
                    next.copy(turns = next.turns.update(turn.id) { it.copy(status = TurnStatus.DONE, final = frame.lastAnswer) }) to emptyList()
                // It arrived, and its answer ended without a word: asking again is the user's to decide.
                else if (newest) next.copy(turns = next.turns.update(turn.id) { it.copy(status = TurnStatus.FAILED, error = "답변을 받지 못했어요") }) to emptyList()
                // Not in the transcript: it never arrived. It ends here, so the chat is not held by it.
                else next.copy(turns = next.turns.update(turn.id) { it.copy(status = TurnStatus.FAILED, error = "보내지 못했어요. 다시 보내 주세요") }) to emptyList()
            running -> catchUp(next, frame)
            frame.status == "error" -> next.copy(turns = next.turns.update(turn.id) {
                it.copy(status = TurnStatus.FAILED, error = "답변 생성 중 오류가 발생했어요")
            }) to emptyList()
            frame.status == "interrupted" -> next.copy(turns = next.turns.update(turn.id) {
                it.copy(status = TurnStatus.STOPPED, final = it.final ?: it.answer.ifEmpty { null })
            }) to emptyList()
            !questionMatches -> next.copy(turns = next.turns.update(turn.id) {
                val partial = it.final ?: it.answer.ifEmpty { null }
                if (partial != null) it.copy(status = TurnStatus.DONE, final = partial)
                else it.copy(status = TurnStatus.FAILED, error = "답변을 받지 못했어요")
            }) to emptyList()
            else -> next.copy(turns = next.turns.update(turn.id) {
                it.copy(status = TurnStatus.DONE, final = frame.lastAnswer ?: it.final ?: it.answer.ifEmpty { null })
            }) to emptyList()
        }
    }

    /** Asks for what the running answer had while the phone was not listening. */
    private fun catchUp(state: AssistantState, frame: AssistantFrame.Reply): Pair<AssistantState, List<AssistantEffect>> {
        val turn = state.activeTurn ?: return state to emptyList()
        val sessionId = state.runtimeId ?: return state to emptyList()
        val epoch = frame.epoch
        if (epoch == null) {
            // A legacy server has no stream to read again; it hands over the answer as it stands.
            val written = frame.inflight?.takeIf { it.length > turn.answer.length } ?: return state to emptyList()
            return state.copy(turns = state.turns.update(turn.id) { it.copy(status = TurnStatus.STREAMING, segments = mapOf(0 to written), pendingChunks = emptyMap()) }) to emptyList()
        }
        val id = state.nextId
        val seen = turn.cursor?.takeIf { it.epoch == epoch }?.seq ?: 0L
        return state.copy(nextId = id + 1, held = emptyList(), calls = state.calls.filterValues { it !is PendingCall.Replay } + (id to PendingCall.Replay(turn.id))) to
            listOf(AssistantEffect.Send(state.gen, AssistantProtocol.eventsSince(id, sessionId, epoch, seen, state.profile)))
    }

    /**
     * The running answer with [replay] put in, then what arrived meanwhile. Without a replay (the server no
     * longer had the events) the answer goes on from what is here; its final text sets it right.
     */
    private fun AssistantState.caughtUp(replay: Replay?): AssistantState {
        val turn = activeTurn ?: return copy(held = emptyList())
        if (replay == null && held.isEmpty() && calls.values.none { it is PendingCall.Replay }) return this
        val seen = turn.cursor
        val usable = replay?.takeIf { it.fromStart || seen != null }
        val begun = when {
            usable == null -> turn
            usable.fromStart -> turn.copy(segments = emptyMap(), pendingChunks = emptyMap(), work = BotWork())
            else -> turn.copy(work = turn.work.upTo(seen?.seq ?: 0L))
        }
        val filled = usable?.frames.orEmpty().fold(begun) { answer, frame -> answer.taking(frame) }
        val last = usable?.frames?.lastOrNull { it.at != null }?.at ?: filled.cursor
        val rest = held.filter { frame -> frame.sessionId == runtimeId && frame.at.let { it == null || last == null || it.epoch != last.epoch || it.seq > last.seq } }
        return copy(held = emptyList(), calls = calls.filterValues { it !is PendingCall.Replay },
            turns = turns.update(turn.id) { rest.fold(filled) { answer, frame -> answer.taking(frame) } })
    }

    /**
     * The running answer took the instruction of [turn]: what was written so far stays with the question
     * before it, and what comes now is the answer to the instruction.
     */
    private fun joined(state: AssistantState, turn: AssistantTurn): AssistantState {
        // The answer ended in the same moment: the server goes on with the instruction as the next one.
        val running = state.activeTurn ?: return state.copy(turns = state.turns.update(turn.id) { it.copy(status = TurnStatus.ACCEPTED) })
        val written = releasePendingChunks(running.segments, running.pendingChunks)
        val sealed = running.copy(status = TurnStatus.DONE, continued = true, segments = written, pendingChunks = emptyMap(), work = running.work.ended())
        val next = turn.copy(status = TurnStatus.ACCEPTED, cursor = running.cursor,
            skip = (written.keys + running.skip.keys).associateWith { (written[it]?.length ?: 0) + (running.skip[it] ?: 0) })
        return state.copy(turns = state.turns.flatMap { if (it.id == running.id) listOf(sealed, next) else if (it.id == turn.id) emptyList() else listOf(it) })
    }

    /** The part of [delta] that is this turn's, counted from where the turn before it ended. */
    private fun AssistantTurn.own(delta: AssistantFrame.Delta): AssistantFrame.Delta? {
        val gone = skip[delta.segment ?: return delta] ?: return delta
        val offset = delta.offset ?: return delta
        return when {
            offset >= gone -> delta.copy(offset = offset - gone)
            offset + delta.text.length <= gone -> null
            else -> delta.copy(text = delta.text.substring(gone - offset), offset = 0)
        }
    }

    private fun AssistantTurn.plus(chunk: AssistantFrame.Delta): AssistantTurn {
        val delta = own(chunk) ?: return copy(cursor = chunk.at ?: cursor)
        val (grown, waiting) = appendChunkWithOrder(segments, pendingChunks, delta)
        return copy(status = TurnStatus.STREAMING, segments = grown, pendingChunks = waiting, cursor = delta.at ?: cursor)
    }

    private fun AssistantTurn.taking(frame: AssistantFrame.Streamed): AssistantTurn = when (frame) {
        is AssistantFrame.Delta -> plus(frame).let { if (it.work.thought == null) it else it.copy(work = it.work.settled()) }
        is AssistantFrame.Tool -> copy(work = work.after(frame))
        is AssistantFrame.Thinking -> copy(work = work.after(frame))
        is AssistantFrame.Tidying -> copy(work = work.copy(tidying = frame.on))
    }

    /** Attaches to the open chat again on a socket that is still up. */
    private fun resume(state: AssistantState, sessionId: String): Pair<AssistantState, List<AssistantEffect>> {
        val stored = state.storedId
        if (sessionId != state.runtimeId || stored == null || state.calls.values.any { it == PendingCall.Resume }) return state to emptyList()
        val id = state.nextId
        return state.copy(nextId = id + 1, calls = state.calls + (id to PendingCall.Resume)) to
            listOf(AssistantEffect.Send(state.gen, AssistantProtocol.resume(id, state.authority, stored, state.profile)))
    }

    /**
     * A turn this screen did not send is running in its chat (started from another device, or before
     * the chat was opened): a turn with what was [asked] there, as far as the server says it, takes its answer.
     */
    private fun watching(state: AssistantState, sessionId: String, asked: String? = null): AssistantState {
        if (sessionId != state.runtimeId || state.activeTurn != null) return state
        // A chat read just now may end with that question already.
        val last = state.history.lastOrNull()?.takeIf { state.turns.isEmpty() && it.role == HistoryRole.USER }
        val question = asked?.let(FileRefs::shown)?.takeUnless { it == last?.text }.orEmpty()
        // nextId is spent on it, so two turns started elsewhere never share an id (a list key).
        return state.copy(nextId = state.nextId + 1, turns = (state.turns + AssistantTurn("remote-${state.nextId}", AssistantMode.ASK, question, asked.orEmpty(),
            status = TurnStatus.STREAMING)).trimFinished())
    }

    /** Applies [change] to the running turn when [sessionId] is this panel's chat. */
    private fun ours(state: AssistantState, sessionId: String, change: (AssistantTurn) -> AssistantTurn): Pair<AssistantState, List<AssistantEffect>> {
        if (sessionId != state.runtimeId) return state to emptyList()
        val turn = state.activeTurn ?: return state to emptyList()
        return state.copy(turns = state.turns.update(turn.id, change)) to emptyList()
    }

    fun appendChunk(segments: Map<Int, String>, delta: AssistantFrame.Delta): Map<Int, String> =
        appendChunkWithOrder(segments, emptyMap(), delta).first

    /**
     * Merges a streamed [delta] into [segments], buffering out-of-order chunks whose offset is beyond
     * the current length in [pendingChunks] and draining them as soon as the missing prefix arrives.
     *
     * Buffering only helps while the missing prefix can still come. When a later chunk lands beyond the
     * oldest buffered one, the chunk that was waited for never arrived (it was lost, a segment started
     * over, or the stream jumped), so the gap is unrecoverable: the buffered text is joined on in offset
     * order instead of being held for the rest of the answer. [releasePendingChunks] does the same when
     * the turn ends.
     */
    fun appendChunkWithOrder(
        segments: Map<Int, String>,
        pendingChunks: Map<Int, Map<Int, String>>,
        delta: AssistantFrame.Delta,
    ): Pair<Map<Int, String>, Map<Int, Map<Int, String>>> {
        val segment = delta.segment ?: segments.keys.maxOrNull() ?: 0
        val current = segments[segment].orEmpty()
        val offset = delta.offset ?: current.length
        val segPending = pendingChunks[segment].orEmpty().toMutableMap()
        if (offset > current.length) {
            val waiting = segPending.keys.minOrNull()
            segPending[offset] = delta.text
            if (waiting != null && offset > waiting) {
                // A chunk overtook the one being waited for: its text was lost, so stop holding.
                return (segments + (segment to joinPending(current, segPending))) to (pendingChunks - segment)
            }
            return segments to (pendingChunks + (segment to segPending.toMap()))
        }
        var merged = mergeAt(current, offset, delta.text)
        while (segPending.isNotEmpty()) {
            val nextOffset = segPending.keys.min()
            if (nextOffset > merged.length) break
            merged = mergeAt(merged, nextOffset, segPending.remove(nextOffset).orEmpty())
        }
        val nextPending = if (segPending.isEmpty()) pendingChunks - segment else pendingChunks + (segment to segPending.toMap())
        return (segments + (segment to merged)) to nextPending
    }

    /**
     * Joins every buffered chunk on in offset order. The stream is over, so nothing will fill the gap
     * any more: what arrived is the answer's tail rather than text to keep waiting on.
     */
    fun releasePendingChunks(
        segments: Map<Int, String>,
        pendingChunks: Map<Int, Map<Int, String>>,
    ): Map<Int, String> {
        if (pendingChunks.isEmpty()) return segments
        return segments.toMutableMap().apply {
            pendingChunks.forEach { (segment, chunks) -> put(segment, joinPending(get(segment).orEmpty(), chunks)) }
        }
    }

    private fun joinPending(current: String, pending: Map<Int, String>): String {
        var joined = current
        pending.keys.sorted().forEach { at -> joined = mergeAt(joined, at, pending.getValue(at)) }
        return joined
    }

    private fun mergeAt(current: String, offset: Int, text: String): String = when {
        offset >= current.length -> current + text
        offset + text.length <= current.length -> current
        else -> current + text.substring(current.length - offset)
    }

    /** The socket is gone: calls die, the chat must be resumed, and an unreceipted question becomes unknown. */
    private fun dropped(state: AssistantState): Pair<AssistantState, List<AssistantEffect>> =
        state.copy(
            calls = emptyMap(),
            runtimeId = null,
            run = null,
            requests = emptyList(),
            held = emptyList(),
            profilesDue = state.profilesDue || state.calls.values.any { it == PendingCall.Profiles },
            soulDue = state.soulDue,
            slash = if (state.slash.loading) state.slash.copy(loading = false, due = true) else state.slash,
            // A photo staged on the old socket's session is uploaded again with the question.
            turns = state.turns.map { turn ->
                // Chunks held for a gap belong to the stream that just ended; nothing will fill it now.
                // What the bot does now is told again with what was missed.
                val kept = turn.copy(pendingChunks = emptyMap(), work = turn.work.ended())
                when (kept.status) {
                    // A command the server may not have resolved is not resent as plain text.
                    TurnStatus.SENDING -> if (kept.command) kept.copy(status = TurnStatus.FAILED, command = false, error = "연결이 끊겨 명령을 실행하지 못했어요")
                        else kept.copy(status = TurnStatus.UNKNOWN)
                    TurnStatus.QUEUED -> kept.copy(attached = emptyMap())
                    // It may have reached the answer or not; sent again on its own it could count twice.
                    TurnStatus.STEERING -> kept.copy(status = TurnStatus.FAILED, error = "지시가 전달됐는지 확인하지 못했어요")
                    else -> kept
                }
            },
        ) to emptyList()

    private fun mint(state: AssistantState, attempt: Int): Pair<AssistantState, List<AssistantEffect>> {
        val gen = state.gen + 1
        return state.copy(gen = gen, link = AssistantLink.Minting(attempt)) to listOf(AssistantEffect.Mint(gen))
    }

    private fun backoff(state: AssistantState, attempt: Int): Pair<AssistantState, List<AssistantEffect>> =
        state.copy(link = AssistantLink.Backoff(attempt)) to
            listOf(AssistantEffect.RetryAfter(state.gen, GatewayMonitorMachine.retryDelayMs(attempt)))

    private fun List<AssistantTurn>.trimFinished(): List<AssistantTurn> {
        val keep = filter { !it.status.active && it.status != TurnStatus.QUEUED }
            .takeLast(MAX_TURNS).map { it.id }.toSet()
        return filter { it.status.active || it.status == TurnStatus.QUEUED || it.id in keep }
    }
    private fun List<AssistantTurn>.update(id: String, change: (AssistantTurn) -> AssistantTurn): List<AssistantTurn> =
        map { if (it.id == id) change(it) else it }
}

/** A typed `/name arg` command. */
data class SlashCommand(val name: String, val arg: String) {
    companion object {
        private val NAME = Regex("^/([A-Za-z0-9][A-Za-z0-9_:.-]*)(?:\\s+([\\s\\S]*))?$")

        fun parse(text: String): SlashCommand? = NAME.matchEntire(text.trim())?.let { SlashCommand(it.groupValues[1], it.groupValues[2].trim()) }
    }
}
