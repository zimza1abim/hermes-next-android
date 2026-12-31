package com.hermeswebui.android.assistant

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import com.hermeswebui.android.R
import kotlin.math.PI
import kotlin.math.sin

/*
 * The parts every native screen is built from. Controls float: white, with a soft shadow, and no
 * outline. Content lies flat on the canvas or in a grey [Ink.Fill] block, without outlines either.
 */

/** The corner of a grouped block and of a message bubble. */
internal val BlockShape = RoundedCornerShape(22.dp)

/** A message bubble. Where bubbles of one answer follow each other, the corners between them are tight on the speaker's side. */
internal fun bubbleShape(joinsAbove: Boolean, joinsBelow: Boolean): Shape =
    if (!joinsAbove && !joinsBelow) BlockShape
    else RoundedCornerShape(topStart = if (joinsAbove) 7.dp else 22.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = if (joinsBelow) 7.dp else 22.dp)

/** A raised surface: over a soft shadow, with a hairline for where the shadow does not show. */
internal fun Modifier.floating(shape: Shape, elevation: Dp = 10.dp): Modifier =
    shadow(elevation, shape, ambientColor = Ink.Shadow, spotColor = Ink.Shadow)
        .clip(shape)
        .background(Ink.Raised)
        .border(1.dp, Ink.Hairline, shape)

/** Gives a little under the finger, the same on every round control. */
@Composable
internal fun pressScale(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, Motion.touch(0.001f), label = "press")
    return scale
}

/**
 * A round icon button. Plain by default; [filled] makes it float over the content, as glass where a
 * conversation scrolls behind it; [primary] makes it the screen's main action.
 */
@Composable
internal fun RoundIcon(icon: ImageVector, label: String, filled: Boolean = false, primary: Boolean = false, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val scale = pressScale(press)
    Box(
        Modifier.size(if (filled) 52.dp else 48.dp).clickable(press, indication = null, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(if (filled) 48.dp else 44.dp).graphicsLayer { scaleX = scale; scaleY = scale }.then(
                when {
                    primary -> Modifier.clip(CircleShape).background(Ink.Primary)
                    filled -> Modifier.glass(CircleShape)
                    else -> Modifier
                }
            ),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (primary) Ink.OnPrimary else Ink.Text, modifier = Modifier.size(22.dp)) }
    }
}

/** A text button: ink when [filled], quiet grey when not, red when it takes something away. */
@Composable
internal fun PillButton(
    label: String,
    filled: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val content = when {
        danger && filled -> Color.White
        danger -> Ink.Red
        filled -> Ink.OnPrimary
        else -> Ink.Text
    }
    val ground = when {
        danger && filled -> Color(0xFFD03325)
        filled -> Ink.Primary
        else -> Ink.FillStrong
    }
    Row(
        modifier.heightIn(min = 48.dp).clip(CircleShape).background(ground)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(label, style = InkType.Label.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = content), maxLines = 1)
    }
}

/** A small capsule beside a row: "설치", "설치됨". [good] tints it green for something that is done. */
@Composable
internal fun RowPill(label: String, icon: ImageVector? = null, good: Boolean = false, onClick: (() -> Unit)? = null) {
    val content = if (good) Ink.Green else Ink.Text
    Box(
        Modifier.heightIn(min = 48.dp)
            .then(if (onClick != null) Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).clip(CircleShape).background(if (good) Ink.GreenFill else Ink.FillStrong).padding(horizontal = 13.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, tint = content, modifier = Modifier.padding(end = 4.dp).size(15.dp))
            Text(label, style = InkType.Label.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = content), maxLines = 1)
        }
    }
}

/** An on/off switch; the row around it is what is tapped. */
@Composable
internal fun InkToggle(on: Boolean) {
    val track by animateColorAsState(if (on) Ink.Primary else Ink.FillStrong, Motion.quick(), label = "track")
    val x = animateDpAsState(if (on) 20.dp else 0.dp, Motion.touch(), label = "thumb")
    Box(Modifier.size(width = 50.dp, height = 30.dp).clip(CircleShape).background(track).padding(3.dp)) {
        Box(Modifier.offset { IntOffset(x.value.roundToPx(), 0) }.size(24.dp).clip(CircleShape).background(if (on) Ink.OnPrimary else Color.White))
    }
}

/** Three dots that rise in turn: someone is writing. */
@Composable
internal fun TypingDots(modifier: Modifier = Modifier, color: Color = Ink.Muted, dot: Dp = 6.dp) {
    val calm = LocalCalmMotion.current
    val wave = if (calm) remember { mutableFloatStateOf(0f) } else {
        rememberInfiniteTransition(label = "typing").animateFloat(0f, 1f, infiniteRepeatable(tween(1_200, easing = LinearEasing)), label = "wave")
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(dot * 0.7f), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            Box(Modifier.size(dot).graphicsLayer {
                val phase = ((wave.value - i * 0.16f) % 1f + 1f) % 1f
                val lift = if (calm || phase >= 0.5f) 0f else sin(phase / 0.5f * PI.toFloat())
                translationY = -lift * dot.toPx() * 0.6f
                alpha = if (calm) 0.7f else 0.4f + 0.6f * lift
            }.clip(CircleShape).background(color))
        }
    }
}

/** A floating menu under the control that opened it. */
@Composable
internal fun InkMenu(expanded: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = Ink.Raised,
        border = if (Ink.dark) BorderStroke(1.dp, Ink.Hairline) else null,
        shadowElevation = 14.dp,
        tonalElevation = 0.dp,
        modifier = modifier,
        content = content,
    )
}

@Composable
internal fun InkMenuRow(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) Ink.Red else Ink.Text
    Row(
        Modifier.widthIn(min = 216.dp).clickable(role = Role.Button, onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Text(label, style = InkType.Row.copy(color = color), maxLines = 1, modifier = Modifier.padding(start = 14.dp))
    }
}

/** A sheet from the bottom edge. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InkSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = Ink.Canvas,
        scrimColor = Ink.Scrim,
        tonalElevation = 0.dp,
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 14.dp).size(width = 36.dp, height = 5.dp).clip(CircleShape).background(Ink.FillStrong)) },
    ) {
        // Dragged or tapped away it slides out by itself. Closed by what was picked in it, its window fades instead of vanishing.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setWindowAnimations(R.style.Motion_HermesSheet) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), content = content)
    }
}

/** A dialog's card. */
@Composable
internal fun InkDialog(onDismiss: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(if (Ink.dark) Ink.Fill else Ink.Raised).verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** Rows that belong together, in one grey block. */
@Composable
internal fun InkGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(BlockShape).background(Ink.Fill), content = content)
}

/** A row of an [InkGroup] or a sheet: an icon, a name, an optional line under it, and what it leads to. */
@Composable
internal fun InkRow(
    icon: ImageVector,
    title: String,
    detail: String? = null,
    danger: Boolean = false,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val color = if (danger) Ink.Red else Ink.Text
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
        Column(Modifier.padding(start = 16.dp, end = 10.dp).weight(1f)) {
            Text(title, style = InkType.Row.copy(color = color), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = InkType.Label.copy(fontSize = 13.sp, lineHeight = 18.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}
