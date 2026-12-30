package com.hermeswebui.android.assistant.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.core.content.ContextCompat
import com.hermeswebui.android.assistant.AssistantController
import com.hermeswebui.android.assistant.ChatActivity
import com.hermeswebui.android.assistant.Motion
import kotlinx.coroutines.launch

/**
 * The call screen. A separate full-screen activity, like a phone call: the conversation is one screen
 * behind it, and the call keeps running when this screen is left.
 *
 * Leaving no longer just finishes: the whole screen shrinks into the strip the conversation is already
 * drawing, and the two share the same rectangle, so the transition reads as one surface.
 */
class VoiceActivity : com.hermeswebui.android.SecureNativeActivity() {

    private val key by lazy { GeminiKey(this) }
    private val store by lazy { VoiceSettingsStore(this) }
    private val assistant by lazy { AssistantController.obtainChats(applicationContext) }
    /** The process-wide call: returning to this screen must not start a second socket. */
    private val controller by lazy { LiveController.obtain(applicationContext) }

    private var botName: String? = null

    private val askMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) dial()
        // Without the permission there is nothing to listen with; the call is closed with a sentence
        // rather than opening a socket first and failing after it connected.
        else controller.fail(VoiceEndReason.ERROR, getString(com.hermeswebui.android.R.string.voice_permission_mic_required))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        com.hermeswebui.android.assistant.HermesFonts.preload(applicationContext)
        com.hermeswebui.android.assistant.HermesThemes.preload(applicationContext)
        botName = intent.getStringExtra(EXTRA_BOT)?.takeIf { it.isNotBlank() }
        val fromBar = intent.getBooleanExtra(EXTRA_FROM_BAR, false)

        // The strip, the notification and a screen Android rebuilt all return to a call. When it is over by
        // then there is nothing to return to, and dialling a new one is not what was tapped.
        val returning = fromBar || intent.getBooleanExtra(EXTRA_RESUME, false) || savedInstanceState != null
        if (returning && LiveController.running() == null) {
            finish()
            return
        }
        if (!returning) controller.reset()

        // The settings first, when there is no key: a call never starts silently without one.
        if (key.get() == null) {
            startActivity(Intent(this, VoiceSettingsActivity::class.java))
            finish()
            return
        }

        requestCall()

        // SOUL.md는 서버에서 읽기만 한다(비공개, 앱에서 수정 불가). 봇이 정해진 뒤에 읽고, 통화는 소켓이 열릴 때 가져다 쓴다.
        assistant.refreshSoul()

        // The bot's picture is what gives the screen its colour, so it is loaded before drawing.
        assistant.loadAvatars()

        setContent {
            val state by controller.state.collectAsState()
            val context = LocalContext.current
            val avatars by assistant.avatars.collectAsState()
            // The main bot is dialled without a name; its picture is under the server's own profile.
            val avatar = avatars[assistant.avatarKey(controller.botName ?: assistant.state.value.bot?.name ?: "default")]
            val accent = remember(avatar) { VoiceTokens.accentFrom(avatar) }
            val palette = remember(accent) { AuraPalette.fromAccent(accent).also { controller.palette = it } }
            val calm = remember { VoiceTokens.calmMotion(context) }
            val scope = rememberCoroutineScope()
            // Out of the strip it grows back to the screen it was folded from; a screen Android rebuilt is just there.
            val unfolds = fromBar && !calm && savedInstanceState == null
            val collapse = remember { CallCollapse(startCollapsed = unfolds) }
            LaunchedEffect(Unit) { if (unfolds) collapse.expand() }
            var entered by remember { mutableStateOf(fromBar) }
            val view = androidx.compose.ui.platform.LocalView.current

            // 상태 전환의 진동: 연결되면 한 번, 오류면 두 번, Hermes가 확인하면 짧게. 봇이 말을 마칠 때마다 듣기로
            // 돌아오므로, 연결 진동은 연결하던 중에서 넘어올 때만 울린다.
            val lastPhase = remember { arrayOf<VoicePhase?>(null) }
            LaunchedEffect(state.phase) {
                val before = lastPhase[0]
                lastPhase[0] = state.phase
                when (state.phase) {
                    is VoicePhase.Listening -> if (before is VoicePhase.Connecting) CallHaptics.connected(view)
                    is VoicePhase.Delegating -> if (before !is VoicePhase.Delegating) CallHaptics.working(view)
                    is VoicePhase.Ended -> if (state.endReason != VoiceEndReason.USER) CallHaptics.error(view)
                    else -> Unit
                }
            }

            // A call that was hung up closes its screen. One that failed stays, with the reason and a retry.
            val hungUp = state.phase is VoicePhase.Ended && state.endReason == VoiceEndReason.USER
            LaunchedEffect(hungUp) {
                if (hungUp) {
                    kotlinx.coroutines.delay(1_400)
                    // Down the way it came up.
                    entered = false
                    if (!calm) kotlinx.coroutines.delay(Motion.GLIDE_MS)
                    finish()
                }
            }

            /** 띠로 접고 채팅으로. 통화는 끊지 않는다. */
            fun leaveToChat(then: (() -> Unit)? = null) {
                scope.launch {
                    collapse.collapse()
                    finish()
                    if (Build.VERSION.SDK_INT >= 34) {
                        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
                    } else {
                        @Suppress("DEPRECATION")
                        overridePendingTransition(0, 0)
                    }
                    then?.invoke()
                }
            }

            // 뒤로 가기 = 띠로 접기(통화 유지).
            androidx.activity.compose.BackHandler { leaveToChat() }

            val actions = remember {
                VoiceCallActions(
                    onHangUp = { if (controller.state.value.phase is VoicePhase.Ended) finish() else controller.hangUp() },
                    onMute = { controller.toggleMute() },
                    onSpeaker = { controller.toggleSpeaker() },
                    onSubtitles = { controller.toggleSubtitles() },
                    onSettings = { context.startActivity(Intent(context, VoiceSettingsActivity::class.java)) },
                    onApprove = controller::answerApproval,
                    // A call that never got to dialling (no permission, another question running) starts over.
                    onRetry = { if (controller.retryable && hasMicrophone()) controller.retry() else requestCall() },
                    onType = {
                        leaveToChat {
                            context.startActivity(
                                Intent(context, ChatActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                            )
                        }
                    },
                )
            }

            // The call rises from the bottom, the way a call screen takes over a phone. Returning from the
            // strip, it is already the right place, so it does not rise again.
            LaunchedEffect(Unit) { entered = true }

            CollapseHost(
                collapse = collapse,
                aura = {},
            ) { alpha ->
                AnimatedVisibility(
                    visible = entered,
                    enter = if (fromBar) androidx.compose.animation.EnterTransition.None
                    else slideInVertically(Motion.glide(IntOffset.VisibilityThreshold)) { it },
                    exit = if (calm) androidx.compose.animation.ExitTransition.None else slideOutVertically(Motion.glide(IntOffset.VisibilityThreshold)) { it },
                ) {
                    VoiceCallScreen(
                        state = state,
                        signals = controller.signals,
                        interruptFlow = controller.interrupt,
                        liveBotText = { controller.liveBotText() },
                        avatar = avatar,
                        palette = palette,
                        accent = accent,
                        title = controller.displayName,
                        // The call's own clock: this screen comes and goes while it runs.
                        startedAt = controller.callStartedAtMs,
                        calm = calm,
                        actions = actions,
                        contentAlpha = alpha,
                    )
                }
            }
        }
    }

    private fun hasMicrophone(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestCall() {
        if (hasMicrophone()) dial() else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
    }

    /** Starts only when no call is already running: coming back to this screen resumes the same call. */
    private fun dial() {
        if (controller.state.value.phase is VoicePhase.Idle || controller.state.value.phase is VoicePhase.Ended) {
            controller.start(
                store.load(), botName,
                context = recentConversation(),
                soul = assistant::soulText,
            )
        }
    }

    /**
     * The last dozen exchanges of the open chat, so the voice does not meet the person for the first time.
     * Deeper recall is Hermes's job (ask_hermes), not a bigger prompt here.
     */
    private fun recentConversation(): String {
        val state = assistant.state.value
        val recent = buildList {
            state.history.takeLast(12).forEach { row ->
                add((if (row.role == com.hermeswebui.android.assistant.HistoryRole.USER) Speaker.ME else Speaker.BOT) to row.text)
            }
            state.turns.takeLast(6).forEach { turn ->
                if (turn.question.isNotBlank()) add(Speaker.ME to turn.question)
                turn.final?.takeIf { it.isNotBlank() }?.let { add(Speaker.BOT to it) }
            }
        }
        val topics = state.profiles.mapNotNull { it.chat?.title } + listOfNotNull(state.title)
        return CallContext.block(recent, topics)
    }

    override fun onDestroy() {
        // Leaving the screen keeps the call; only the hang-up button, the notification, an error or the
        // socket ending stops it.
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_BOT = "bot"
        private const val EXTRA_FROM_BAR = "from_bar"
        private const val EXTRA_RESUME = "resume"

        /** Back to the running call, from its notification. Never dials. */
        fun resumeIntent(context: Context): Intent = Intent(context, VoiceActivity::class.java)
            .putExtra(EXTRA_RESUME, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun intent(context: Context, botName: String?, fromBar: Boolean = false): Intent =
            Intent(context, VoiceActivity::class.java)
                .putExtra(EXTRA_BOT, botName)
                .putExtra(EXTRA_FROM_BAR, fromBar)

        fun start(context: Context, botName: String?, fromBar: Boolean = false) {
            context.startActivity(intent(context, botName, fromBar).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
