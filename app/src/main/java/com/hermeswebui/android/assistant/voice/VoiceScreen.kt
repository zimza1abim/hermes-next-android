package com.hermeswebui.android.assistant.voice

import android.os.SystemClock
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.CommandBox
import com.hermeswebui.android.assistant.InkType
import com.hermeswebui.android.assistant.LocalCalmMotion
import com.hermeswebui.android.assistant.StringResolver
import com.hermeswebui.android.assistant.pressScale
import com.hermeswebui.android.assistant.rememberStringResolver
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The call screen's callbacks; one object per activity so recomposition does not rebuild them. */
class VoiceCallActions(
    val onHangUp: () -> Unit,
    val onMute: () -> Unit,
    val onSpeaker: () -> Unit,
    val onSubtitles: () -> Unit,
    val onSettings: () -> Unit,
    /** 허용 / 거절 for the approval card the call is showing. */
    val onApprove: (Boolean) -> Unit,
    /** Starts the call again after an error ended it. */
    val onRetry: () -> Unit,
    /** 글자로: 띠로 접고 채팅 입력창으로. */
    val onType: () -> Unit,
)

/**
 * The call screen: an aura that answers the voice, kinetic captions that follow the audio, and one
 * glass pill. Values live in [CallTokens]; the mood table in [AuraMoods].
 */
@Composable
internal fun VoiceCallScreen(
    state: VoiceState,
    signals: CallSignals,
    interruptFlow: StateFlow<InterruptMark?>,
    liveBotText: () -> String,
    avatar: ImageBitmap?,
    palette: AuraPalette,
    accent: Color,
    /** What the screen calls the bot; its profile id when it has no other name. */
    title: String?,
    startedAt: Long,
    calm: Boolean,
    actions: VoiceCallActions,
    contentAlpha: () -> Float = { 1f },
) {
    val view = LocalView.current
    val botName = title?.takeIf { it.isNotBlank() } ?: "Hermes"
    val animator = remember { AuraAnimator() }
    val interrupt by interruptFlow.collectAsState()
    var interruptedRecently by remember { mutableStateOf(false) }
    LaunchedEffect(interrupt?.seq) {
        interrupt ?: return@LaunchedEffect
        interruptedRecently = true
        launch { animator.flashNow(calm) }
        CallHaptics.interrupt(view)
        VoiceTrace.mark(LiveController.UI_INTERRUPT_STATE)
        delay(CallTokens.InterruptHoldMs)
        interruptedRecently = false
    }
    val mood = AuraMoods.moodOf(state, interruptedRecently)
    LaunchedEffect(mood, calm) { animator.go(mood, calm) }
    val tier = rememberAuraTier()
    val frame = rememberCallFrame(
        signals, animator, calm,
        detail = { tier.detail },
        skipEveryOther = { tier.halfRate },
    )
    var screenSizePx by remember { mutableStateOf(Size.Zero) }

    // 그리기 직후에 한 번만 찍는 측정 마크(끼어들기·생각 중 화면 지연).
    val pendingMark = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
    LaunchedEffect(interrupt?.seq) { if (interrupt != null) pendingMark.set(LiveController.UI_INTERRUPT_DRAWN) }
    LaunchedEffect(mood) { if (mood == AuraMood.Thinking) pendingMark.set(LiveController.UI_THINKING_DRAWN) }

    Box(Modifier.fillMaxSize().onSizeChanged { screenSizePx = it.toSize() }) {
        AuraLayer(
            uniforms = frame.uniforms,
            frameTick = { frame.frameTick },
            palette = palette,
            modifier = Modifier.fillMaxSize().drawWithContent {
                drawContent()
                pendingMark.getAndSet(null)?.let { VoiceTrace.mark(it) }
            },
        )
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = contentAlpha() }.statusBarsPadding()) {
            CallTopBar(state, botName, avatar, startedAt, accent, actions.onSettings, actions.onSpeaker, actions.onSubtitles)
        }

        val strings = rememberStringResolver()
        val model = captionModel(
            state = state,
            botName = botName,
            interrupt = interrupt,
            interruptedRecently = interruptedRecently,
            liveBotText = liveBotText(),
            clock = formatClock(if (startedAt == 0L) 0 else SystemClock.elapsedRealtime() - startedAt),
            strings = strings,
        )
        // Between the name above and the buttons below, however low the window is.
        BoxWithConstraints(
            Modifier.fillMaxSize().graphicsLayer { alpha = contentAlpha() }.statusBarsPadding().navigationBarsPadding()
                .padding(top = CallTokens.CaptionTop, bottom = CallTokens.PillBottom + CallTokens.PillHeight),
        ) {
            val lead = minOf(120.dp, maxHeight * 0.25f)
            if (state.subtitlesOn || model is CaptionModel.Centered) {
                CaptionArea(
                    model, { frame.revealedChars }, calm,
                    if (model is CaptionModel.Centered) Modifier.padding(top = lead) else Modifier,
                )
            } else {
                Text(
                    stringResource(R.string.voice_screen_subtitles_off_hint),
                    style = InkType.Label.copy(color = CallTokens.CaptionHint),
                    modifier = Modifier.padding(horizontal = CallTokens.CaptionHPadding).padding(top = lead),
                )
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .graphicsLayer { alpha = contentAlpha() }
                .navigationBarsPadding()
                .padding(bottom = CallTokens.PillBottom, start = 22.dp, end = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            state.approval?.let {
                ApprovalSheet(it, actions)
                Spacer(Modifier.height(10.dp))
            }
            val ended = state.phase is VoicePhase.Ended
            // Every end the caller did not ask for says why and offers a way on; a dropped line said nothing.
            val failed = ended && state.endReason != VoiceEndReason.USER
            if (failed) {
                // The reason itself stands under "통화 종료", in the captions' place.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                    GlassChip(stringResource(R.string.voice_screen_retry)) { actions.onRetry() }
                    GlassChip(stringResource(R.string.voice_topbar_settings_label)) { actions.onSettings() }
                }
            }
            CallPill(
                muted = state.muted,
                // After a failure the red button closes the screen.
                ended = ended && !failed,
                actions = actions,
                backdrop = { origin, m ->
                    AuraLayer(
                        frame.uniforms, { frame.frameTick }, palette, m,
                        screenSize = { screenSizePx }, origin = origin,
                    )
                },
            )
        }
    }
}

@Composable
private fun ApprovalSheet(approval: VoiceApproval, actions: VoiceCallActions) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(VoiceTokens.Glass)
            .border(1.dp, VoiceTokens.GlassBorder, RoundedCornerShape(26.dp))
            .padding(16.dp),
    ) {
        Text(stringResource(R.string.voice_screen_approval_needed), style = InkType.Body.copy(color = VoiceTokens.TextStrong, fontWeight = FontWeight.SemiBold))
        if (approval.tool.isNotBlank()) Text(approval.tool, style = InkType.Meta.copy(color = VoiceTokens.TextMuted))
        if (approval.command != null) Text(approval.prompt, style = InkType.Label.copy(color = VoiceTokens.TextMuted), modifier = Modifier.padding(top = 4.dp))
        CommandBox(approval.command ?: approval.prompt, ink = VoiceTokens.TextStrong, ground = Color.White.copy(alpha = 0.08f), hint = VoiceTokens.TextMuted, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassChip(stringResource(R.string.voice_screen_approval_allow), Color(0xFF157A4A), solid = true) { actions.onApprove(true) }
            GlassChip(stringResource(R.string.assistant_approval_deny)) { actions.onApprove(false) }
        }
    }
}

@Composable
private fun GlassChip(label: String, accent: Color = VoiceTokens.GlassBorder, solid: Boolean = false, onClick: () -> Unit) {
    Bouncy(onClick, label) {
        Box(
            Modifier.clip(CircleShape)
                .background(if (solid) accent.copy(alpha = 0.85f) else VoiceTokens.Glass)
                .border(1.dp, if (solid) Color.Transparent else VoiceTokens.GlassBorder, CircleShape)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) { Text(label, style = InkType.Label.copy(color = VoiceTokens.TextStrong)) }
    }
}

/** A press that gives: down to 0.92 and back on a spring, the same on every control. */
@Composable
internal fun Bouncy(onClick: () -> Unit, label: String, enabled: Boolean = true, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val scale = pressScale(interaction)
    Box(
        Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) { content() }
}

@Composable
internal fun StatusDot(state: VoiceState, accent: Color, size: Dp = 7.dp) {
    val phase = state.phase
    val pulse = if (LocalCalmMotion.current) null else rememberInfiniteTransition(label = "dot").animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(if (phase is VoicePhase.Connecting || phase is VoicePhase.Reconnecting) 520 else 1_500),
            RepeatMode.Reverse,
        ),
        label = "dotPulse",
    )
    val colour = when {
        phase is VoicePhase.Reconnecting -> VoiceTokens.Reconnecting
        phase is VoicePhase.Ended -> VoiceTokens.TextFaint
        state.muted -> VoiceTokens.TextMuted
        else -> accent
    }
    Box(Modifier.size(size).graphicsLayer { alpha = pulse?.value ?: 1f }.clip(CircleShape).background(colour))
}

internal fun statusLine(state: VoiceState, strings: StringResolver): String = when (val phase = state.phase) {
    VoicePhase.Idle -> strings.get(R.string.voice_status_idle)
    VoicePhase.Connecting -> strings.get(R.string.voice_status_connecting_ellipsis)
    VoicePhase.Listening -> strings.get(if (state.muted) R.string.voice_status_muted else R.string.voice_status_listening)
    VoicePhase.ModelSpeaking -> strings.get(R.string.voice_status_speaking)
    is VoicePhase.Delegating -> strings.get(R.string.voice_status_delegating_detail, phase.request.take(18))
    is VoicePhase.Reconnecting -> strings.get(R.string.voice_status_reconnecting)
    is VoicePhase.Ended -> strings.get(R.string.voice_status_ended)
}

internal fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}
