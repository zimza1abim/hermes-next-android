package com.hermeswebui.android.assistant.voice

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.HermesMark
import com.hermeswebui.android.assistant.InkType
import com.hermeswebui.android.assistant.StringResolver
import com.hermeswebui.android.assistant.rememberStringResolver
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CallTopBar(
    state: VoiceState,
    botName: String,
    avatar: ImageBitmap?,
    startedAt: Long,
    accent: Color,
    onSettings: () -> Unit = {},
    onSpeaker: () -> Unit = {},
    onSubtitles: () -> Unit = {},
) {
    val type = CallTypeScale.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CallTokens.ScreenHPadding)
            .padding(top = CallTokens.TopBarTop)
            .heightIn(min = CallTokens.TopBarHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarDot(avatar, CallTokens.AvatarDot, seed = state.botName)
        Spacer(Modifier.size(CallTokens.NameGap))
        // 이름을 누르면 메뉴, 길게 누르면 바로 음성 설정.
        Text(
            botName,
            style = InkType.Display.copy(fontSize = type.name, lineHeight = TextUnit.Unspecified, color = CallTokens.TextStrong),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).combinedClickable(
                onClick = { menu = true },
                onClickLabel = stringResource(R.string.voice_menu),
                onLongClick = onSettings,
                onLongClickLabel = stringResource(R.string.voice_topbar_settings_label),
                role = Role.Button,
            ),
        )
        Spacer(Modifier.size(CallTokens.StatusGap + 2.dp))
        val strings = rememberStringResolver()
        Row(
            Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CallTokens.StatusGap),
        ) {
            StatusDot(state, accent, CallTokens.StatusDot)
            Text(callStatus(state, strings), style = InkType.Label.copy(fontSize = type.status, lineHeight = TextUnit.Unspecified, color = CallTokens.TextMuted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CallTimer(startedAt)
        CallMenu(menu, { menu = it }, state.speakerOn, state.subtitlesOn, onSpeaker, onSubtitles, onSettings)
    }
}

/** What a call can do besides talking, by name; the long presses on the pill's buttons are the short way to the same. */
@Composable
private fun CallMenu(
    open: Boolean, onOpen: (Boolean) -> Unit, speakerOn: Boolean, subtitlesOn: Boolean,
    onSpeaker: () -> Unit, onSubtitles: () -> Unit, onSettings: () -> Unit,
) {
    val label = stringResource(R.string.voice_menu)
    Box {
        Box(
            Modifier.padding(start = 4.dp).size(CallTokens.TopBarHeight).clip(CircleShape)
                .clickable(role = Role.Button) { onOpen(true) }.semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.MoreVert, null, tint = CallTokens.TextMuted, modifier = Modifier.size(22.dp)) }
        // The call is dark in every theme, and so is its menu.
        DropdownMenu(
            open, { onOpen(false) }, shape = RoundedCornerShape(22.dp), containerColor = CallTokens.MenuBg,
            border = BorderStroke(1.dp, VoiceTokens.GlassBorder), tonalElevation = 0.dp,
        ) {
            @Composable
            fun row(icon: ImageVector, text: Int, act: () -> Unit) = Row(
                Modifier.widthIn(min = 200.dp).clickable(role = Role.Button) { onOpen(false); act() }.heightIn(min = 50.dp).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, tint = CallTokens.TextStrong, modifier = Modifier.size(20.dp))
                Text(stringResource(text), style = InkType.Row.copy(color = CallTokens.TextStrong), modifier = Modifier.padding(start = 14.dp))
            }
            row(if (speakerOn) Icons.Rounded.PhoneInTalk else Icons.AutoMirrored.Rounded.VolumeUp, if (speakerOn) R.string.voice_menu_earpiece else R.string.voice_menu_speaker, onSpeaker)
            row(if (subtitlesOn) Icons.Rounded.SubtitlesOff else Icons.Rounded.Subtitles, if (subtitlesOn) R.string.voice_menu_subtitles_off else R.string.voice_menu_subtitles_on, onSubtitles)
            row(Icons.Rounded.Settings, R.string.voice_topbar_settings_label, onSettings)
        }
    }
}

/** 기존 statusLine에서 Delegating의 요청문을 뺐다(칩으로 옮김). */
internal fun callStatus(state: VoiceState, strings: StringResolver): String = when (state.phase) {
    is VoicePhase.Delegating -> strings.get(R.string.voice_status_delegating)
    VoicePhase.Listening -> when {
        state.muted -> strings.get(R.string.voice_status_muted)
        state.awaitingReply -> strings.get(R.string.voice_status_thinking)
        else -> strings.get(R.string.voice_status_listening)
    }
    VoicePhase.Connecting -> strings.get(R.string.voice_status_connecting)
    else -> statusLine(state, strings)
}

/** 타이머만 1초마다 재구성된다(화면 전체가 아니라). */
@Composable
fun CallTimer(startedAt: Long) {
    val type = CallTypeScale.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    com.hermeswebui.android.assistant.WhileShown(startedAt) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1_000 - (now - startedAt).mod(1_000L))
        }
    }
    val text = formatClock(if (startedAt == 0L) 0 else now - startedAt)
    val shape = RoundedCornerShape(CallTokens.TimerRadius)
    val elapsedCd = stringResource(R.string.voice_topbar_elapsed_cd, text)
    Box(
        Modifier.clip(shape).background(CallTokens.TimerBg).border(1.dp, CallTokens.TimerBorder, shape)
            .padding(horizontal = CallTokens.TimerPadH, vertical = CallTokens.TimerPadV)
            .semantics { contentDescription = elapsedCd },
    ) {
        Text(
            text,
            style = InkType.Meta.copy(
                fontSize = type.timer, lineHeight = TextUnit.Unspecified,
                color = CallTokens.TextMuted,
                letterSpacing = CallTokens.TimerLetterSpacing,
            ),
        )
    }
}

/** 프사 점. 프사가 없으면 [seed] 봇의, 앱 목록과 같은 얼굴. 메인 봇은 흰색이다(통화 화면은 늘 어둡다). */
@Composable
fun AvatarDot(avatar: ImageBitmap?, size: Dp, seed: String? = null) {
    if (avatar == null) {
        HermesMark(seed = seed, size = size * 1.15f, ink = Color.White, onInk = CallTokens.Base)
        return
    }
    Box(
        Modifier
            .size(size)
            .drawBehind {
                val glow = CallTokens.AvatarGlow.toPx()
                drawCircle(
                    Brush.radialGradient(
                        listOf(CallTokens.AvatarGlowColor, Color.Transparent),
                        center,
                        this.size.minDimension / 2 + glow,
                    ),
                    radius = this.size.minDimension / 2 + glow,
                )
            }
            .border(CallTokens.AvatarRing, CallTokens.AvatarRingColor, CircleShape)
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(avatar, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
    }
}
