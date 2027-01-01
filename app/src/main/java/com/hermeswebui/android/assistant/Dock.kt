package com.hermeswebui.android.assistant

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R
import kotlin.math.roundToInt

/** The places the dock leads to. Each is a page of its own, and back goes from any of them to the chats. */
internal enum class DockTab(val pane: Pane, val icon: ImageVector, @param:StringRes val label: Int) {
    CHATS(Pane.LIST, Icons.Rounded.ChatBubbleOutline, R.string.dock_chats),
    DISCOVER(Pane.READ, Icons.Outlined.Explore, R.string.dock_discover),
    ROUTINES(Pane.CRON, Icons.Rounded.Schedule, R.string.menu_cron_title),
}

/** What a page leaves free at its end, so its last row can be scrolled clear of the dock. */
internal val DOCK_ROOM = 116.dp

private val DOCK_HEIGHT = 64.dp

/** What the dock shows and does on every page it stands on. */
internal class DockModel(val news: Set<DockTab>, val onTab: (DockTab) -> Unit, val onVoice: () -> Unit, val onMenu: () -> Unit)

/** The dock of the page one is on, for what its title offers; null on a page without one. */
private val LocalDock = compositionLocalOf<DockModel?> { null }

/**
 * The dock: glass over the lower end of a page, with the places of the app and, last, the call.
 * Every page has its own at the same spot, so going from one to the next only the page seems to change. Beside a
 * conversation that goes, it grows with the list.
 */
@Composable
internal fun Dock(at: DockTab, model: DockModel, modifier: Modifier = Modifier) {
    val ground = Ink.Backdrop
    val room = LocalListRoom.current
    Box(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.55f to ground.copy(alpha = 0.82f), 1f to ground))
            .navigationBarsPadding()
            .layout { measurable, limits ->
                val width = (limits.maxWidth - room.missing.roundToInt()).coerceAtLeast(0)
                val placed = measurable.measure(limits.copy(minWidth = width, maxWidth = width))
                layout(limits.maxWidth, placed.height) { placed.place(0, 0) }
            }
            .padding(start = 14.dp, end = 14.dp, top = 24.dp, bottom = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(DOCK_HEIGHT).glass(CircleShape, 14.dp).gleam().padding(5.dp).selectableGroup()) {
            DockTab.entries.forEach { tab ->
                val press = remember { MutableInteractionSource() }
                val label = stringResource(tab.label)
                Place(tab.icon, label, label, tab == at, tab in model.news, press, Modifier.selectable(tab == at, press, indication = null, role = Role.Tab) { model.onTab(tab) })
            }
            // No place to be at: it begins a call from wherever one is.
            val press = remember { MutableInteractionSource() }
            Place(
                Icons.Rounded.Call, stringResource(R.string.dock_call), stringResource(R.string.chat_action_voice_start), selected = false, news = false, press,
                Modifier.clickable(press, indication = null, role = Role.Button, onClick = model.onVoice),
            )
        }
    }
}

/** One piece of the dock. [tap] says what a touch does; [says] is its name for who cannot see it. */
@Composable
private fun RowScope.Place(icon: ImageVector, label: String, says: String, selected: Boolean, news: Boolean, press: MutableInteractionSource, tap: Modifier) {
    val scale = pressScale(press)
    val fresh = stringResource(R.string.dock_news)
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(if (selected) Ink.Text.copy(alpha = if (Ink.dark) 0.14f else 0.08f) else Color.Transparent)
            .then(tap)
            .semantics {
                contentDescription = says
                if (news) stateDescription = fresh
            }
            .graphicsLayer { scaleX = scale; scaleY = scale },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Icon(icon, null, tint = Ink.Text, modifier = Modifier.size(23.dp))
            if (news) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-2).dp).size(8.dp).clip(CircleShape).background(Ink.Accent))
        }
        // The name is in the description already.
        Text(label, style = InkType.Meta.copy(fontSize = 11.sp, lineHeight = 14.sp, color = Ink.Text, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp).clearAndSetSemantics { })
    }
}

/** Light caught by the upper edge of a piece of glass. */
@Composable
private fun Modifier.gleam(): Modifier {
    val light = Color.White
    return border(1.dp, if (Ink.dark) Brush.verticalGradient(listOf(light.copy(alpha = 0.26f), light.copy(alpha = 0.05f))) else Brush.verticalGradient(listOf(light, light.copy(alpha = 0.1f))), CircleShape)
}

/** A page the dock stands on. What is in it goes on under the dock and can be seen through it. */
@Composable
internal fun DockPage(at: DockTab, model: DockModel, content: @Composable ColumnScope.() -> Unit) {
    val backdrop = rememberBackdrop()
    Box(Modifier.fillMaxSize().background(Ink.Backdrop)) {
        CompositionLocalProvider(LocalDock provides model) {
            Column(Modifier.fillMaxSize().backdropSource(backdrop).background(Ink.Backdrop).statusBarsPadding().imePadding(), content = content)
        }
        CompositionLocalProvider(LocalBackdrop provides backdrop) { Dock(at, model, Modifier.align(Alignment.BottomCenter)) }
    }
}

/** A page that was opened from one the dock stands on, in the same colours and without the dock. */
@Composable
internal fun LeafPage(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().background(Ink.Backdrop).statusBarsPadding().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)), content = content)

/** The name of a page the dock leads to, large, with what can be done there ([HeadAction]) and the menu beside it. */
@Composable
internal fun DockTitle(title: String, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 10.dp, bottom = 6.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = InkType.Display, maxLines = 1, modifier = Modifier.weight(1f))
        LocalDock.current?.let { dock -> HeadActions(dock.onMenu, actions = actions) }
    }
}
