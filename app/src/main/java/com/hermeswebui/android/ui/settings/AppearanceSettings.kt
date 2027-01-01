package com.hermeswebui.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.Brightness
import com.hermeswebui.android.assistant.Choice
import com.hermeswebui.android.assistant.HermesThemes
import com.hermeswebui.android.assistant.Ink
import com.hermeswebui.android.assistant.InkTheme
import com.hermeswebui.android.assistant.InkType
import com.hermeswebui.android.assistant.isInkDark
import com.hermeswebui.android.data.ServerType

@Composable
internal fun serverTypeLabel(type: ServerType): String = stringResource(when (type) {
    ServerType.UNSPECIFIED -> R.string.server_type_unspecified
    ServerType.AGENT -> R.string.server_type_agent
    ServerType.WEBUI -> R.string.server_type_webui
})

/** Which frontend a server was labelled as. */
@Composable
internal fun ServerTypeBadge(type: ServerType) {
    if (type == ServerType.UNSPECIFIED) return
    Text(
        serverTypeLabel(type), style = InkType.Meta.copy(color = Ink.Text, fontWeight = FontWeight.Medium),
        modifier = Modifier.clip(CircleShape).background(Ink.FillStrong).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
internal fun ServerTypePicker(selected: ServerType, onSelect: (ServerType) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.server_type_title), style = InkType.Label.copy(color = Ink.Text, fontWeight = FontWeight.Medium))
        // The other frontend is no longer offered; a profile that was labelled so before keeps its label.
        Choices {
            ServerType.entries.filter { it != ServerType.WEBUI || it == selected }.forEach { type -> Choice(serverTypeLabel(type), selected == type) { onSelect(type) } }
        }
        Text(stringResource(R.string.server_type_hint), style = InkType.Meta)
    }
}

/** The colour theme of the native screens, the same choice the chats' own menu offers. */
@Composable
internal fun ThemePicker() {
    val context = LocalContext.current
    val dark = isInkDark()
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.settings_theme_title), style = InkType.Row)
        Choices {
            InkTheme.entries.forEach { theme ->
                Choice(
                    stringResource(if (theme == InkTheme.MONO) R.string.settings_theme_mono else R.string.settings_theme_rose),
                    HermesThemes.current == theme, onFill = true, dot = theme.palette(dark).primary,
                ) { HermesThemes.pick(context, theme) }
            }
        }
        Text(stringResource(R.string.settings_brightness_title), style = InkType.Row, modifier = Modifier.padding(top = 10.dp))
        Choices {
            Brightness.entries.forEach { choice ->
                Choice(
                    stringResource(when (choice) {
                        Brightness.PHONE -> R.string.settings_brightness_phone
                        Brightness.LIGHT -> R.string.settings_brightness_light
                        Brightness.DARK -> R.string.settings_brightness_dark
                    }),
                    HermesThemes.brightness == choice, onFill = true,
                ) { HermesThemes.pick(context, choice) }
            }
        }
        Text(stringResource(R.string.settings_theme_hint), style = InkType.Meta)
    }
}
