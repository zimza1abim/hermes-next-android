package com.hermeswebui.android.assistant

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import com.hermeswebui.android.launcher.AppShortcuts
import com.hermeswebui.android.launcher.LauncherIcon
import com.hermeswebui.android.launcher.LauncherIconManager

/** The two icons the home screen can show the app with. */
@Composable
internal fun AppIcons() {
    val context = LocalContext.current.applicationContext
    val icons = remember { LauncherIconManager(context) }
    var blue by remember { mutableStateOf(icons.selectedIcon() == LauncherIcon.BLUE) }
    fun pick(wanted: Boolean) {
        if (wanted == blue || !icons.choose(wanted)) return
        blue = wanted
        // The shortcuts of an entry go with it.
        Thread { runCatching { AppShortcuts.publish(context, icons.selectedIcon()) } }.start()
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 24.dp)) {
        Text(stringResource(R.string.icon_title), style = InkType.Label, modifier = Modifier.padding(horizontal = 6.dp).padding(bottom = 8.dp))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconChoice(R.drawable.launcher_agent_glass, R.drawable.launcher_agent_figure, stringResource(R.string.icon_own), !blue) { pick(false) }
            IconChoice(R.drawable.launcher_blue_ground, R.drawable.launcher_blue_figure, stringResource(R.string.icon_blue), blue) { pick(true) }
        }
        Text(stringResource(R.string.icon_note), style = InkType.Label, modifier = Modifier.padding(horizontal = 6.dp).padding(top = 10.dp))
    }
}

@Composable
private fun IconChoice(ground: Int, figure: Int, label: String, chosen: Boolean, onPick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(26.dp)).selectable(chosen, role = Role.RadioButton, onClick = onPick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(84.dp).then(if (chosen) Modifier.border(2.5.dp, Ink.Primary, RoundedCornerShape(26.dp)) else Modifier).padding(5.dp).clip(RoundedCornerShape(21.dp))) {
            // A launcher shows the middle 72 of the 108 dp both layers are drawn on.
            Image(painterResource(ground), null, Modifier.fillMaxSize().scale(1.5f))
            Image(painterResource(figure), null, Modifier.fillMaxSize().scale(1.5f))
        }
        Text(label, style = InkType.Label.copy(color = if (chosen) Ink.Text else Ink.Muted, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal), modifier = Modifier.padding(top = 6.dp))
    }
}
