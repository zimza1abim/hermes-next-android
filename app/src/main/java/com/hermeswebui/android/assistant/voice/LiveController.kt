package com.hermeswebui.android.assistant.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.hermeswebui.android.assistant.AssistantController
import com.hermeswebui.android.assistant.AssistantLink
import com.hermeswebui.android.assistant.AssistantState
import com.hermeswebui.android.webapp.GatewayEvent
import com.hermeswebui.android.webapp.RpcId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs one call: owns the state machine, and is the only place that touches the socket, the audio and
 * Hermes.
 *
 * Every exit — hang-up, key refusal, quota, network, a bug — ends in [VoiceEffect.Cleanup], and
 * [cleanup] is the single function that releases anything. Two teardown paths is how a microphone
 * indicator stays lit after a call.
 */
class LiveController private constructor(
    private val context: Context,
    private val key: GeminiKey,
    private val assistant: AssistantController,
    private val audio: LiveAudio = LiveAudio(context),
    private val onService: (Boolean) -> Unit = {},
    private val onMuted: () -> Unit = {},
) {

    private val handler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state

    /** 봇 한 턴의 자막 글자 ↔ 오디오 시각. 화면은 이걸 글자 단위로 읽는다. */
    val captions = CaptionTimeline()

    private val _interrupt = MutableStateFlow<InterruptMark?>(null)
    /** 끼어들기 순간의 자막 스냅샷. seq가 바뀌면 화면이 섬광·흐림 처리를 한다. */
    val interrupt: StateFlow<InterruptMark?> = _interrupt
    private var interruptSeq = 0

    /** 띠(채팅 화면)가 쓰는 색. 통화 화면이 프사에서 뽑아 넣는다. */
    @Volatile
    var palette: AuraPalette = AuraPalette.Nova

    /** 채팅 화면의 띠가 읽는 시작 시각. */
    val callStartedAtMs: Long get() = callStartedAt

    /** 화면 프레임 루프가 끌어오는 값. StateFlow가 아니라 잠금 없는 읽기다. */
    val signals: CallSignals = object : CallSignals {
        override fun micLevel(): Float = if (_state.value.muted) 0f else audio.amplitude()
        override fun playbackLevel(): Float = audio.playbackLevel()
        override fun revealedChars(): Int = captions.revealedChars(audio.playedFrames())
    }

    /** 이번 봇 턴의 자막 원문(커밋 뒤에도 마지막 줄을 그리기 위해). */
    fun liveBotText(): String = captions.currentText()

    private var socket: LiveSocket? = null
    private var ticker: Runnable? = null
    private var drainer: Runnable? = null
    private var reconnect: Runnable? = null
    private val ownerId = java.util.UUID.randomUUID().toString()
    private var callGeneration = 0L
    private var cleanedUp = false
    private var firstAudioMarked = false
    private var callStartedAt = 0L

    /** How many transcript lines have already been echoed into the conversation. */
    private var echoed = 0

    /** 첫 마디를 한 번만 보내기 위한 표시. */
    private var greeted = false
    /** The foreground service is up; a reconnect must not start it, and its clock, again. */
    private var serviceOn = false
    /** Another app holds the audio for now: nothing is recorded or played until it comes back. */
    private var focusLost = false
    private var micRestarts = 0
    private val scope = CoroutineScope(Dispatchers.Main)
    private var chatWatch: Job? = null
    /** The approval on the card, and the questions the call was already told about. */
    private var shownApproval: RpcId? = null
    private val toldQuestions = mutableSetOf<String>()

    /** Which bot the call belongs to; used for its persona, avatar and name. */
    var botName: String? = null
        private set

    /** The chat this call was made from, read once its first connection opens; null until then. */
    private var memory: CallContext.Memory? = null

    /** The bot's name as people see it; [botName] is its profile's id. */
    val displayName: String?
        get() = botName?.let { id -> assistant.state.value.profiles.firstOrNull { it.name == id }?.title ?: id }

    /** A call got as far as dialling, so [retry] has settings and a bot to dial again. */
    var retryable = false
        private set

    fun start(settings: VoiceSettings, bot: String?) {
        // A second start would drop the reference to the live socket and leave it streaming: the old
        // call is ended through the one teardown before the new one opens.
        if (!cleanedUp && _state.value.phase !is VoicePhase.Ended && _state.value.phase !is VoicePhase.Idle) {
            hangUp()
            cleanup(_state.value.endReason ?: VoiceEndReason.USER)
        }
        if (key.get() == null) {
            // On a fresh state: the one of a call that is over takes nothing in any more, this reason included.
            cleanedUp = false
            retryable = false
            val ended = LiveMachine.reduce(VoiceState(), VoiceInput.Fatal(VoiceEndReason.KEY_MISSING, "Gemini 키가 없어요."), now())
            _state.value = ended.state
            // No socket or mic exists yet, but the teardown is still the one path that owns the service
            // and the timers; running it here keeps a refused call from leaving either behind.
            cleanup(VoiceEndReason.KEY_MISSING)
            return
        }
        if (assistant.state.value.profile != bot && !assistant.selectProfile(bot)) {
            retryable = false
            _state.value = VoiceState()
            cleanedUp = false
            dispatch(VoiceInput.Fatal(VoiceEndReason.ERROR, "진행 중 질문을 마친 뒤 이 봇에게 전화해 주세요."))
            return
        }
        botName = bot
        beginCall()
        assistant.refreshSoul()
        val state = LiveMachine.reduce(_state.value, VoiceInput.Connect(settings, bot), now())
        _state.value = state.state
        apply(state.effects)
        watchChat()
    }

    /** What every new call starts with, dialled or retried. */
    private fun beginCall() {
        callGeneration++
        cleanedUp = false
        retryable = true
        clearActive?.let(handler::removeCallbacks)
        clearActive = null
        callStartedAt = now()
        firstAudioMarked = false
        echoed = 0
        greeted = false
        memory = null
        focusLost = false
        micRestarts = 0
        shownApproval = null
        toldQuestions.clear()
        captions.endTurn()
        VoiceTrace.reset()
        active.value = this
    }

    /** Forgets a finished call, so the next screen does not open on how the last one ended. */
    fun reset() {
        if (running() != null) return
        clearActive?.let(handler::removeCallbacks)
        clearActive = null
        active.value = null
        retryable = false
        cleanedUp = false
        callStartedAt = 0L
        _state.value = VoiceState()
    }

    fun hangUp() = dispatch(VoiceInput.HangUp)

    fun toggleMute() = dispatch(VoiceInput.ToggleMute)

    fun toggleSpeaker() {
        dispatch(VoiceInput.ToggleSpeaker)
        audio.route(_state.value.speakerOn)
    }

    fun toggleSubtitles() = dispatch(VoiceInput.ToggleSubtitles)

    /** Ends the call with a sentence the screen can show, without opening anything first. */
    fun fail(reason: VoiceEndReason, notice: String) = dispatch(VoiceInput.Fatal(reason, notice))

    /** Dials a call that ended again, with [settings] and the key as they are now: what made it fail may have been changed there. */
    fun retry(settings: VoiceSettings) {
        if (_state.value.phase !is VoicePhase.Ended) return
        _state.value = _state.value.copy(settings = settings)
        beginCall()
        dispatch(VoiceInput.Retry)
        watchChat()
    }

    /** A real call, Siri or another app took the audio: stop, then resume when it comes back. */
    fun audioFocusLost(permanent: Boolean = false) {
        focusLost = true
        audio.stopPlayback()
        audio.stopMicrophone()
        // A transient loss gets the call back; a permanent one would leave a silent call running.
        if (permanent) dispatch(VoiceInput.Fatal(VoiceEndReason.ERROR, "다른 앱이 오디오를 가져갔어요. 통화를 끝냈어요."))
    }

    fun audioFocusRegained() {
        focusLost = false
        if (!_state.value.muted) apply(listOf(VoiceEffect.StartMicrophone))
    }

    /** 허용 / 거절 on the call's card: the answer goes to Hermes, the card goes away and the call carries on. */
    fun answerApproval(allow: Boolean) {
        shownApproval?.let { assistant.approve(it, allow) }
        dispatch(VoiceInput.ApprovalResolved)
    }

    /**
     * Follows the conversation the call belongs to. This lives with the call and not with its screen: an
     * approval raised while the call is folded into the strip, or the phone is locked, must reach it too.
     */
    private fun watchChat() {
        chatWatch?.cancel()
        if (cleanedUp) return
        chatWatch = scope.launch { assistant.state.collect(::onChat) }
    }

    private fun onChat(chat: AssistantState) {
        if (cleanedUp) return
        // By id, not by "a card is up": the second of two approvals used to be waited on and never shown.
        val approval = chat.requests.filterIsInstance<GatewayEvent.ApprovalRequested>().firstOrNull()
        if (approval?.rpcId != shownApproval) {
            shownApproval = approval?.rpcId
            if (approval != null) dispatch(VoiceInput.ApprovalRequested(VoiceApproval(
                id = approval.rpcId.json,
                tool = approval.toolName.orEmpty(),
                prompt = (approval.description ?: approval.command).orEmpty(),
                command = approval.command.takeIf { approval.description != null },
            ))) else if (_state.value.approval != null) dispatch(VoiceInput.ApprovalResolved)
        }
        // Hermes asking back can only be answered on its card in the chat. Unsaid, the caller waits out the
        // 90 seconds for an answer that is waiting for them.
        chat.requests.filterIsInstance<GatewayEvent.ClarifyRequested>().firstOrNull { it.rpcId.json !in toldQuestions }?.let { ask ->
            toldQuestions += ask.rpcId.json
            val question = ask.questions.mapNotNull { it.question?.takeIf(String::isNotBlank) }.joinToString(" / ")
            socket?.send(LiveProtocol.textTurn("Hermes가 되물었어: \"$question\". 대화 화면의 질문 카드에서 답해 달라고 짧게 알려 줘."))
        }
        val pending = _state.value.pendingCall
        if (pending != null && unreachable(chat.link)) dispatch(VoiceInput.HermesFailed(pending.id, HandOffFailure.Unreachable))
    }

    /** The screen is going away for good. */
    fun close() {
        if (!cleanedUp) dispatch(VoiceInput.HangUp)
        cleanup(_state.value.endReason ?: VoiceEndReason.USER)
    }

    fun amplitude(): Float = audio.amplitude()

    /** How long the running call has been up; 0 when nothing is running. */
    fun elapsedMs(): Long = if (callStartedAt == 0L) 0 else now() - callStartedAt

    // ---- inputs ---------------------------------------------------------

    private fun dispatch(input: VoiceInput) {
        check(Looper.myLooper() == handler.looper) { "Voice events must run on main" }
        val before = _state.value
        val transition = LiveMachine.reduce(before, input, now())
        _state.value = transition.state
        // The line dropped: the captions of the sentence it cut are over, whatever comes next is a new one.
        if (transition.state.phase is VoicePhase.Reconnecting && before.phase !is VoicePhase.Reconnecting) captions.endTurn()
        if (transition.state.muted != before.muted && serviceOn) onMuted()
        echoVoiceLines(transition.state)
        apply(transition.effects)
    }

    /**
     * The call writes into the conversation while it happens: each finished line is shown at once, from
     * the same transcript the call screen is already drawing. Nothing is sent — the record at the end is.
     */
    private fun echoVoiceLines(state: VoiceState) {
        if (state.transcript.size <= echoed) return
        state.transcript.drop(echoed).forEach { line ->
            assistant.appendVoiceLine(me = line.speaker == Speaker.ME, text = line.text)
        }
        echoed = state.transcript.size
    }

    private fun now(): Long = SystemClock.elapsedRealtime()

    // ---- effects --------------------------------------------------------

    private fun apply(effects: List<VoiceEffect>) {
        effects.forEach { effect ->
            when (effect) {
                is VoiceEffect.OpenSocket -> openSocket(effect.handle)
                VoiceEffect.CloseSocket -> {
                    socket?.close()
                    socket = null
                }
                VoiceEffect.StartMicrophone -> {
                    val current = _state.value
                    if (current.muted || focusLost || (current.phase !is VoicePhase.Listening &&
                        current.phase !is VoicePhase.ModelSpeaking &&
                        current.phase !is VoicePhase.Delegating)) return@forEach
                    when {
                        !audio.hasMicrophonePermission() ->
                            dispatch(VoiceInput.Fatal(VoiceEndReason.ERROR, "마이크 권한이 없어서 통화를 할 수 없어요."))
                        // The device can refuse the recorder (busy, no microphone). Saying nothing leaves a
                        // call that looks connected and never hears anything.
                        !startMicrophone() ->
                            dispatch(VoiceInput.Fatal(VoiceEndReason.ERROR, "마이크를 열지 못했어요. 다른 앱이 쓰고 있는지 확인해 주세요."))
                    }
                }
                VoiceEffect.StopMicrophone -> audio.stopMicrophone()
                is VoiceEffect.Play -> {
                    // Under a phone call the bot stays quiet; what it says meanwhile is in the captions.
                    if (!focusLost) audio.play(effect.pcm)
                    scheduleDrainCheck()
                }
                VoiceEffect.StopPlayback -> {
                    audio.stopPlayback()
                    VoiceTrace.mark(PLAYBACK_CLEARED)
                }
                is VoiceEffect.AskHermes -> askHermes(effect)
                is VoiceEffect.AnswerModel -> {
                    socket?.send(effect.payload)
                    VoiceTrace.mark(RESULT_SENT, if (effect.isError) "error" else "ok")
                }
                is VoiceEffect.ScheduleReconnect -> {
                    reconnect?.let(handler::removeCallbacks)
                    reconnect = Runnable { dispatch(VoiceInput.ReconnectNow) }
                    handler.postDelayed(reconnect!!, effect.delayMs)
                }
                is VoiceEffect.AnnounceApproval -> {
                    // The model is told, in words, so it does not go silent while the card waits.
                    socket?.send(LiveProtocol.textTurn(
                        "승인 요청이 떴어요. 화면에 카드를 띄웠으니 \"화면에서 허용해 줄래?\"라고 짧게 말해 줘."
                    ))
                }
                is VoiceEffect.Cleanup -> cleanup(effect.reason)
            }
        }
        scheduleTicker()
    }

    private fun openSocket(handle: String?) {
        if (cleanedUp || _state.value.cleanedUp) return
        val settings = _state.value.settings
        fun config(before: List<VoiceLine>, told: String) = LiveSetup(
            model = settings.model,
            voice = settings.voiceFor(botName),
            instructions = PersonaBuilder.instructionsFor(
                botName, settings, name = ownName(settings), role = assistant.roleText(), soul = assistant.soulText(),
                clock = CallContext.clock(System.currentTimeMillis()),
                before = told,
            ),
            handOff = settings.handOff,
            resumeHandle = handle,
            withHistory = before.isNotEmpty(),
            languageCode = settings.languageCode(),
        )
        val apiKey = key.get()
        if (apiKey == null) {
            dispatch(VoiceInput.Fatal(VoiceEndReason.KEY_MISSING, "Gemini 키가 없어요."))
            return
        }
        socket?.close()
        socket = null
        val generation = callGeneration
        var created: LiveSocket? = null
        var before = emptyList<VoiceLine>()
        created = LiveSocket(
            onOpened = {
                if (!isCurrentSocket(cleanedUp, generation, callGeneration, socket, created)) return@LiveSocket
                scope.launch {
                    val known = remembered()
                    if (!isCurrentSocket(cleanedUp, generation, callGeneration, socket, created)) return@launch
                    // A resumed session still has its turns, but not the instructions it was set up with.
                    val told = if (settings.model.takesHistory) "" else CallContext.told(if (handle == null) known else memory?.lines.orEmpty())
                    before = if (settings.model.takesHistory && handle == null) known else emptyList()
                    created?.send(LiveProtocol.setup(config(before, told)))
                }
            },
            onText = { text ->
                if (!isCurrentSocket(cleanedUp, generation, callGeneration, socket, created)) return@LiveSocket
                LiveProtocol.parse(text).forEach { event ->
                    when (event) {
                        is LiveEvent.VoiceActivity -> VoiceTrace.mark(
                            if (event.type.endsWith("END")) VOICE_END else VOICE_START, event.type)
                        LiveEvent.Interrupted -> {
                            VoiceTrace.mark(INTERRUPTED)
                            // StopPlayback(=flush)보다 먼저 스냅샷: 아직 재생 위치가 살아 있다.
                            val snap = captions.snapshot(audio.playedFrames())
                            _interrupt.value = InterruptMark(
                                ++interruptSeq, snap.text, snap.revealedChars, SystemClock.elapsedRealtime(),
                            )
                            captions.endTurn()
                        }
                        is LiveEvent.ToolCall -> VoiceTrace.mark(TOOL_CALL)
                        is LiveEvent.Audio -> {
                            if (!firstAudioMarked) {
                                firstAudioMarked = true
                                VoiceTrace.mark(FIRST_AUDIO)
                            }
                            captions.onAudio(event.pcm.size / 2, event.sampleRate, audio.enqueuedFrames())
                        }
                        is LiveEvent.OutputTranscript -> captions.onTranscript(event.text, audio.enqueuedFrames())
                        LiveEvent.TurnComplete -> captions.endTurn()
                        LiveEvent.SetupComplete -> {
                            VoiceTrace.mark(CONNECTED)
                            if (before.isNotEmpty()) created?.send(LiveProtocol.history(before))
                            if (!greeted) {
                                greeted = true
                                created?.send(LiveProtocol.textTurn(CallContext.opening(memory ?: CallContext.Memory(), System.currentTimeMillis())))
                            }
                        }
                        else -> Unit
                    }
                    dispatch(VoiceInput.Server(event))
                }
            },
            onClosed = { reason ->
                if (!isCurrentSocket(cleanedUp, generation, callGeneration, socket, created)) return@LiveSocket
                onSocketClosed(reason)
            },
        ).also {
            socket = it
            it.connect(GeminiKey.endpoint(apiKey))
        }
        if (!serviceOn) {
            serviceOn = true
            onService(true)
        }
        audio.setSpeed(settings.speed)
        audio.route(_state.value.speakerOn)
        // A real phone call or another app's audio stops the call and lets it come back (AC-31); the
        // microphone is not left running under a phone call.
        audio.requestFocus(
            onLost = { permanent -> audioFocusLost(permanent) },
            onRegained = ::audioFocusRegained,
        )
    }

    /**
     * What a new session has to be told was said: the chat the call came from, and the call itself so far. The
     * chat may still be on its way when the call was made from one just opened, and so may what the bot is told
     * about itself; they are waited for, not for long.
     */
    private suspend fun remembered(): List<VoiceLine> {
        val chat = memory ?: run {
            withTimeoutOrNull(CHAT_WAIT_MS) { assistant.state.first { !it.reading } }
            CallContext.of(assistant.state.value).also { memory = it }
        }
        return CallContext.newest(chat.lines + _state.value.transcript)
    }

    /** What the bot calls itself: its name as people see it, the one in the voice settings, or the main bot's given one. */
    private fun ownName(settings: VoiceSettings): String? =
        settings.nameFor(displayName) ?: assistant.state.value.bot?.takeIf { it.title != it.name }?.title

    private fun onSocketClosed(reason: String?) {
        // Closing is ours during teardown; a late callback from it would schedule a reconnect for a call
        // that already ended.
        if (cleanedUp) return
        val cause = LiveClose.of(reason)
        VoiceTrace.mark("closed", reason.orEmpty().take(80))
        when (cause) {
            // A stale resume handle is refused every time; it is dropped before the reconnect is scheduled.
            LiveClose.STALE_HANDLE -> {
                if (_state.value.handle != null) dispatch(VoiceInput.HandleRejected)
                dispatch(VoiceInput.SocketClosed)
            }
            LiveClose.DROPPED -> dispatch(VoiceInput.SocketClosed)
            else -> dispatch(VoiceInput.Fatal(cause.reason, cause.notice))
        }
    }

    private fun startMicrophone(): Boolean {
        val generation = callGeneration
        return audio.startMicrophone(onDead = { onMicDead(generation) }) { pcm -> onMicChunk(pcm, generation) }
    }

    /** The recorder died under the call: opened again a few times, then said out loud rather than left deaf. */
    private fun onMicDead(generation: Long) {
        handler.post {
            if (cleanedUp || generation != callGeneration) return@post
            VoiceTrace.mark("mic_dead", "${micRestarts + 1}")
            audio.stopMicrophone()
            if (++micRestarts > MAX_MIC_RESTARTS) dispatch(VoiceInput.Fatal(VoiceEndReason.ERROR, "마이크가 멈췄어요. 다른 앱이 쓰고 있는지 확인해 주세요."))
            else apply(listOf(VoiceEffect.StartMicrophone))
        }
    }

    private fun onMicChunk(pcm: ByteArray, generation: Long) {
        // AudioRecord owns its worker; only main touches the active socket and call state.
        handler.post {
            val current = _state.value
            if (cleanedUp || generation != callGeneration || current.muted || current.cleanedUp) return@post
            val phase = current.phase
            if (phase is VoicePhase.Listening || phase is VoicePhase.ModelSpeaking ||
                phase is VoicePhase.Delegating) socket?.send(LiveProtocol.audioChunk(pcm))
        }
    }

    private fun askHermes(effect: VoiceEffect.AskHermes) {
        VoiceTrace.mark(HERMES_ASK)
        // Signed out or no gateway: the question would wait in a queue nobody empties, and the caller 90 seconds.
        if (unreachable(assistant.state.value.link)) {
            dispatch(VoiceInput.HermesFailed(effect.callId, HandOffFailure.Unreachable))
            return
        }
        val generation = callGeneration
        assistant.askVoice(question = effect.request, submissionId = "$ownerId-$generation-${effect.submissionId}") { turn ->
            VoiceTrace.mark(HERMES_ANSWER)
            handler.post {
                if (cleanedUp || generation != callGeneration) return@post
                val failure = if (turn.text == null) HandOffFailure.Error(turn.error) else null
                if (failure != null) dispatch(VoiceInput.HermesFailed(effect.callId, failure))
                else dispatch(VoiceInput.HermesDone(effect.callId, HermesHandOff.polish(turn.text)))
            }
        }
    }

    private fun scheduleTicker() {
        val phase = _state.value.phase
        val active = phase is VoicePhase.Connecting || phase is VoicePhase.Listening ||
            phase is VoicePhase.ModelSpeaking || phase is VoicePhase.Delegating
        if (!active || cleanedUp) {
            ticker?.let(handler::removeCallbacks)
            ticker = null
            return
        }
        if (ticker != null) return
        ticker = object : Runnable {
            override fun run() {
                dispatch(VoiceInput.Tick)
                if (!cleanedUp) handler.postDelayed(this, 1_000)
            }
        }.also { handler.postDelayed(it, 1_000) }
    }

    /** Playback finishing is what returns the bot to listening; checked while anything is queued. */
    private fun scheduleDrainCheck() {
        if (drainer != null) return
        drainer = object : Runnable {
            override fun run() {
                if (audio.playbackIdle()) {
                    drainer = null
                    dispatch(VoiceInput.AudioDrained)
                } else {
                    handler.postDelayed(this, 120)
                }
            }
        }.also { handler.postDelayed(it, 120) }
    }

    /**
     * The single teardown. The machine hands it the whole resource list; this function releases every
     * one of them by name, so no resource can be forgotten by one exit path and remembered by another.
     */
    private fun cleanup(reason: VoiceEndReason) {
        if (cleanedUp) return
        cleanedUp = true
        callGeneration++
        assistant.cancelVoiceWaiters()
        chatWatch?.cancel()
        chatWatch = null
        VoiceTrace.mark(CLEANED_UP, reason.name)
        leaveCallRecord()
        ticker?.let(handler::removeCallbacks)
        drainer?.let(handler::removeCallbacks)
        reconnect?.let(handler::removeCallbacks)
        ticker = null
        drainer = null
        reconnect = null
        audio.release()
        socket?.close()
        socket = null
        serviceOn = false
        onService(false)
        // Release CallBarHost's subscription after its 1.4s exit animation finishes.
        clearActive?.let(handler::removeCallbacks)
        val generation = callGeneration
        clearActive = Runnable {
            if (cleanedUp && callGeneration == generation && active.value === this) {
                active.value = null
            }
        }.also { handler.postDelayed(it, 1_600L) }
    }

    private var clearActive: Runnable? = null

    /**
     * The call's own transcript, left in the conversation.
     *
     * A call is not a chat message stream, so without this the record of what was said disappears with
     * the call screen; the plan's promise is that the conversation still has it afterwards.
     */
    private fun leaveCallRecord() {
        val state = _state.value
        val lines = buildList {
            addAll(state.transcript)
            if (state.myPartial.isNotBlank()) add(VoiceLine(Speaker.ME, state.myPartial.trim()))
            if (state.botPartial.isNotBlank()) add(VoiceLine(Speaker.BOT, state.botPartial.trim()))
        }
        val seconds = if (callStartedAt == 0L) 0 else ((now() - callStartedAt) / 1000).toInt()
        val clock = "%02d:%02d".format(seconds / 60, seconds % 60)
        val record = CallRecord.text(clock, displayName, lines, titled = memory?.lines?.isNotEmpty() == true)
        // Submitted as a turn, not written locally: only a submitted turn becomes a session the sidebar
        // and a later restart can show.
        assistant.recordVoiceCall(record)
        if (record.isNotEmpty()) recorded.tryEmit(Unit)
    }

    companion object {
        /**
         * The call, one per process.
         *
         * It outlives the call screen on purpose: the plan keeps the call running when the user goes
         * back to the conversation, and the notification's 끊기/음소거 reach it through [VoiceService]
         * even when no activity is alive. A per-activity controller would either drop the call or start
         * a second socket on return.
         */
        @Volatile
        private var shared: LiveController? = null

        /** 통화가 진행 중일 때 그 컨트롤러. 채팅 화면의 띠가 구독한다. */
        val active = MutableStateFlow<LiveController?>(null)

        /** A call ended and left its record, which Hermes is summing up, in the open chat. */
        val recorded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        fun obtain(context: Context): LiveController = shared ?: synchronized(this) {
            shared ?: LiveController(
                context = context.applicationContext,
                key = GeminiKey(context.applicationContext),
                assistant = AssistantController.obtainChats(context.applicationContext),
                onService = { running ->
                    if (running) VoiceService.start(context.applicationContext, shared?.displayName)
                    else VoiceService.stop(context.applicationContext)
                },
                onMuted = { VoiceService.refresh(context.applicationContext) },
            ).also { shared = it }
        }

        /** The call, when one is actually in progress. */
        fun running(): LiveController? = shared?.takeIf { it.state.value.phase !is VoicePhase.Ended && it.state.value.phase !is VoicePhase.Idle }

        private const val MAX_MIC_RESTARTS = 3
        private const val CHAT_WAIT_MS = 1_500L

        /** Hermes cannot be asked until the user does something about it; a dropped line is not that. */
        internal fun unreachable(link: AssistantLink): Boolean = link == AssistantLink.SignedOut || link == AssistantLink.Unsupported

        internal fun isCurrentSocket(
            cleanedUp: Boolean,
            callbackGen: Long,
            currentGen: Long,
            currentSocket: Any?,
            callbackSocket: Any?,
        ): Boolean = !cleanedUp && callbackGen == currentGen && callbackSocket != null && currentSocket === callbackSocket

        const val VOICE_START = "vad_start"
        const val VOICE_END = "speech_end"
        const val FIRST_AUDIO = "first_audio"
        const val INTERRUPTED = "interrupted"
        const val PLAYBACK_CLEARED = "playback_cleared"
        const val TOOL_CALL = "tool_call"
        const val HERMES_ASK = "hermes_ask"
        const val HERMES_ANSWER = "hermes_answer"
        const val RESULT_SENT = "result_sent"
        const val CONNECTED = "connected"
        const val CLEANED_UP = "cleaned_up"

        /** 화면 쪽 지연 측정: 소켓 수신 → 그린 프레임. */
        const val UI_INTERRUPT_STATE = "ui_interrupt_state"
        const val UI_INTERRUPT_DRAWN = "ui_interrupt_drawn"
        const val UI_THINKING_DRAWN = "ui_thinking_drawn"
    }
}
