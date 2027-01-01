package com.hermeswebui.android.assistant

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R

internal const val APP_MARK = "Hermes"

/**
 * The app's blue mark and its name, at the head of the list; a tap leads home. Beside a conversation the name may not fit: then it is
 * left out and not cut, and comes back last when the list grows.
 */
@Composable
internal fun AppMark(onHome: () -> Unit, modifier: Modifier = Modifier) = Box(modifier) {
    val room = LocalListRoom.current
    val press = remember { MutableInteractionSource() }
    val scale = pressScale(press)
    Row(
        Modifier.heightIn(min = 48.dp).clickable(press, indication = null, onClickLabel = stringResource(R.string.chat_go_home), role = Role.Button, onClick = onHome)
            .semantics { contentDescription = APP_MARK }.graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0.5f) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))) {
            // A launcher shows the middle 72 of the 108 dp both layers are drawn on.
            Image(painterResource(R.drawable.launcher_blue_ground), null, Modifier.fillMaxSize().scale(1.5f))
            Image(painterResource(R.drawable.launcher_blue_figure), null, Modifier.fillMaxSize().scale(1.5f))
        }
        Text(
            APP_MARK, style = InkType.Display.copy(fontSize = 22.sp, lineHeight = 28.sp), maxLines = 1, softWrap = false,
            // The name is in the description already.
            modifier = Modifier.clearAndSetSemantics { }.padding(start = 10.dp)
                .graphicsLayer { alpha = (1f - room.missing / NAME_FADE.toPx()).coerceIn(0f, 1f) }
                .layout { measurable, limits ->
                    val name = measurable.measure(Constraints())
                    val fits = name.width <= limits.maxWidth
                    layout(if (fits) name.width else 0, if (fits) name.height else 0) { if (fits) name.place(0, 0) }
                },
        )
    }
}

private val NAME_FADE = 48.dp

/** What can be done on a page the dock stands on, in one piece of glass as the dock; the menu is always last. */
@Composable
internal fun HeadActions(onMenu: () -> Unit, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) =
    Row(modifier.height(48.dp).glass(CircleShape).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        actions()
        HeadAction(Icons.Rounded.MoreHoriz, stringResource(R.string.menu_title), onMenu)
    }

@Composable
internal fun HeadAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val scale = pressScale(press)
    Box(
        Modifier.width(44.dp).height(48.dp).clickable(press, indication = null, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Ink.Text, modifier = Modifier.size(22.dp).graphicsLayer { scaleX = scale; scaleY = scale }) }
}
