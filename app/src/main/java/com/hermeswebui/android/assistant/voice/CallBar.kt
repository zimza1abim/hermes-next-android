package com.hermeswebui.android.assistant.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.AssistantController
import com.hermeswebui.android.assistant.InkType
import com.hermeswebui.android.assistant.Motion
import com.hermeswebui.android.assistant.rememberCalmMotion
import com.hermeswebui.android.assistant.rememberStringResolver
import kotlinx.coroutines.delay

/** 채팅 화면 루트 맨 위에 둔다. 통화가 없으면 아무것도 그리지 않는다. */
@Composable
fun CallBarHost(modifier: Modifier = Modifier) {
    val controller by LiveController.active.collectAsState()
    val c = controller ?: return
    val state by c.state.collectAsState()
    val phase = state.phase
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(phase is VoicePhase.Ended, phase is VoicePhase.Idle) {
        visible = phase !is VoicePhase.Idle
        // 종료된 통화도 1.4초는 보여 준다(통화 화면과 같은 시간).
        if (phase is VoicePhase.Ended) { delay(1_400); visible = false }
    }
    val calm = rememberCalmMotion()
    AnimatedVisibility(
        visible = visible,
        enter = Motion.unfold(calm),
        exit = Motion.fold(calm),
        modifier = modifier,
    ) {
        CallBar(c, state)
    }
}

@Composable
fun CallBar(controller: LiveController, state: VoiceState) {
    val context = LocalContext.current
    val type = CallTypeScale.current
    val botName = controller.displayName?.takeIf { it.isNotBlank() } ?: "Hermes"
    val shape = RoundedCornerShape(CallTokens.BarRadius)
    val animator = remember { AuraAnimator() }
    val mood = AuraMoods.moodOf(state, interruptedRecently = false)
    val calm = rememberCalmMotion()
    LaunchedEffect(mood, calm) { animator.go(mood, calm) }
    val frame = rememberCallFrame(
        controller.signals, animator, calm,
        detail = { 2f }, heightMap = { 0.18f + 0.24f * it },
    )
    val strings = rememberStringResolver()
    val openCallLabel = stringResource(R.string.voice_bar_open_call)
    val activeBarCd = stringResource(R.string.voice_bar_active_cd, botName)
    val hangUpLabel = stringResource(R.string.voice_bar_hang_up)
    Box(
        Modifier
            .statusBarsPadding()
            .padding(top = CallTokens.BarTop, start = CallTokens.BarHPadding, end = CallTokens.BarHPadding)
            .fillMaxWidth()
            .height(CallTokens.BarHeight)
            .shadow(28.dp, shape, ambientColor = CallTokens.BarShadow, spotColor = CallTokens.BarShadow)
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = openCallLabel) {
                VoiceActivity.start(context, state.botName, fromBar = true)
            }
            .semantics(mergeDescendants = true) { contentDescription = activeBarCd },
    ) {
        AuraLayer(
            uniforms = frame.uniforms,
            frameTick = { frame.frameTick },
            palette = controller.palette,
            modifier = Modifier.matchParentSize(),
            mini = true,
        )
        Box(Modifier.matchParentSize().border(1.dp, CallTokens.BarInnerBorder, shape))
        Row(
            Modifier.matchParentSize().padding(start = CallTokens.BarPadStart, end = CallTokens.BarPadEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CallTokens.BarGap),
        ) {
            val chats = remember { AssistantController.obtainChats(context.applicationContext) }
            val avatars by chats.avatars.collectAsState()
            val face = state.botName ?: chats.state.collectAsState().value.profiles.firstOrNull { it.own }?.name
            AvatarDot(avatar = face?.let { avatars[chats.avatarKey(it)] }, size = CallTokens.BarAvatar, seed = state.botName)
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(botName, style = InkType.Display.copy(fontSize = type.barName, lineHeight = TextUnit.Unspecified, color = CallTokens.TextStrong), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(callStatus(state, strings), style = InkType.Label.copy(fontSize = type.barStatus, lineHeight = TextUnit.Unspecified, color = CallTokens.TextMuted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BarTimer(controller.callStartedAtMs)
            Box(
                Modifier.size(CallTokens.BarEnd).clip(CircleShape).background(CallTokens.HangUp)
                    .clickable(role = Role.Button, onClickLabel = hangUpLabel) { controller.hangUp() }
                    .semantics { contentDescription = hangUpLabel },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.CallEnd, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun BarTimer(startedAt: Long) {
    val type = CallTypeScale.current
    var now by remember { mutableLongStateOf(startedAt) }
    com.hermeswebui.android.assistant.WhileShown(startedAt) {
        while (true) {
            now = android.os.SystemClock.elapsedRealtime()
            delay(1_000)
        }
    }
    Text(
        formatClock(if (startedAt == 0L) 0 else (now - startedAt).coerceAtLeast(0L)),
        style = InkType.Meta.copy(fontSize = type.barTimer, lineHeight = TextUnit.Unspecified, color = CallTokens.BarTimer),
    )
}
