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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
    enabled: Boolean = true,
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
        modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else 0.4f).clip(CircleShape).background(ground)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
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

/** One of a row of choices: ink when picked, grey when not. [onFill] is for choices on a grey block, [dot] a colour that goes with the name. */
@Composable
internal fun Choice(label: String, selected: Boolean, onFill: Boolean = false, dot: Color? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(if (selected) Ink.Primary else if (Ink.dark || onFill) Ink.FillStrong else Ink.Fill)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 40.dp).padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The ring keeps a colour in sight that is the same as the ground.
        if (dot != null) Box(Modifier.padding(end = 8.dp).size(14.dp).clip(CircleShape).background(dot).border(1.dp, if (selected) Ink.OnPrimary else Ink.Hairline, CircleShape))
        Text(label, style = InkType.Label.copy(fontWeight = FontWeight.Medium, color = if (selected) Ink.OnPrimary else Ink.Text), maxLines = 1)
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

/**
 * A text to fill in, with its name above it in the same block; without a [label] the [hint] says what goes there. [onFill] is for a field on a grey block, which it
 * would not stand out from. [note] says more under it, in red when something is [wrong].
 */
@Composable
internal fun InkField(
    value: String,
    onValue: (String) -> Unit,
    label: String?,
    modifier: Modifier = Modifier,
    hint: String = "",
    note: String? = null,
    wrong: Boolean = false,
    onFill: Boolean = false,
    readOnly: Boolean = false,
    secret: Boolean = false,
    lines: Int = 1,
    keyboard: KeyboardType = KeyboardType.Text,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.fillMaxWidth()) {
        BasicTextField(
            value, onValue, readOnly = readOnly, singleLine = lines == 1, maxLines = lines, textStyle = InkType.Body, cursorBrush = SolidColor(Ink.Accent),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = if (secret || keyboard == KeyboardType.Uri || keyboard == KeyboardType.Password) false else null),
            modifier = Modifier.fillMaxWidth().semantics {
                if (label == null) contentDescription = hint
                if (wrong) error(note.orEmpty())
            },
        ) { words ->
            Row(
                Modifier.fillMaxWidth().clip(shape).background(if (onFill || Ink.dark) Ink.Raised else Ink.Fill)
                    .then(if (wrong) Modifier.border(1.5.dp, Ink.Red, shape) else Modifier)
                    .padding(start = 16.dp, end = if (trailing == null) 16.dp else 4.dp, top = if (label == null) 14.dp else 10.dp, bottom = if (label == null) 14.dp else 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    if (label != null) Text(label, style = InkType.Meta.copy(color = if (wrong) Ink.Red else Ink.Muted))
                    Box(Modifier.padding(top = 1.dp)) {
                        if (value.isEmpty() && hint.isNotEmpty()) Text(hint, style = InkType.Body.copy(color = Ink.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        words()
                    }
                }
                trailing?.invoke()
            }
        }
        if (note != null) Text(note, style = InkType.Meta.copy(color = if (wrong) Ink.Red else Ink.Muted), modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
    }
}

/** Something to turn on or off, with what it does; the whole row is tapped. */
@Composable
internal fun ToggleRow(title: String, detail: String?, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, style = InkType.Row)
            if (detail != null) Text(detail, style = InkType.Meta)
        }
        InkToggle(on)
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
