package com.hermeswebui.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.Brightness
import com.hermeswebui.android.assistant.HermesThemes
import com.hermeswebui.android.assistant.InkTheme
import com.hermeswebui.android.assistant.isInkDark
import com.hermeswebui.android.data.ServerType

@Composable
internal fun serverTypeLabel(type: ServerType): String = stringResource(when (type) {
    ServerType.UNSPECIFIED -> R.string.server_type_unspecified
    ServerType.AGENT -> R.string.server_type_agent
    ServerType.WEBUI -> R.string.server_type_webui
})

@Composable
internal fun ServerTypeBadge(type: ServerType) {
    if (type == ServerType.UNSPECIFIED) return
    val dark = isInkDark()
    val background = if (type == ServerType.AGENT) (if (dark) Color(0xFF1B3557) else Color(0xFFDCEBFF)) else if (dark) Color(0xFF463500) else Color(0xFFFFE6A6)
    val foreground = if (type == ServerType.AGENT) (if (dark) Color(0xFFCFE2FF) else Color(0xFF123F7D)) else if (dark) Color(0xFFFFE08A) else Color(0xFF573B00)
    Surface(color = background, contentColor = foreground, shape = MaterialTheme.shapes.small) {
        Text(
            serverTypeLabel(type),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
internal fun ServerTypePicker(selected: ServerType, onSelect: (ServerType) -> Unit) {
    Column {
        Text(stringResource(R.string.server_type_title), style = MaterialTheme.typography.titleSmall)
        // A vertical selector stays readable at large font sizes and on narrow phones.
        // The other frontend is no longer offered; a profile that was labelled so before keeps its label.
        ServerType.entries.filter { it != ServerType.WEBUI || it == selected }.forEach { type ->
            FilterChip(
                selected = selected == type,
                onClick = { onSelect(type) },
                label = { Text(serverTypeLabel(type)) },
                leadingIcon = if (type == ServerType.UNSPECIFIED) null else ({
                    Box(Modifier.size(12.dp).background(
                        if (type == ServerType.AGENT) Color(0xFF1976D2) else Color(0xFFB8860B),
                        CircleShape
                    ))
                })
            )
        }
        Text(stringResource(R.string.server_type_hint), style = MaterialTheme.typography.bodySmall)
    }
}

/** The colour theme of the native screens, the same choice the chats' own menu offers. */
@Composable
internal fun ThemePicker() {
    val context = LocalContext.current
    val dark = isInkDark()
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(stringResource(R.string.settings_theme_title), style = MaterialTheme.typography.titleSmall)
        InkTheme.entries.forEach { theme ->
            FilterChip(
                selected = HermesThemes.current == theme,
                onClick = { HermesThemes.pick(context, theme) },
                label = { Text(stringResource(if (theme == InkTheme.MONO) R.string.settings_theme_mono else R.string.settings_theme_rose)) },
                leadingIcon = { Box(Modifier.size(14.dp).background(theme.palette(dark).primary, CircleShape)) }
            )
        }
        Text(stringResource(R.string.settings_brightness_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
        Brightness.entries.forEach { choice ->
            FilterChip(
                selected = HermesThemes.brightness == choice,
                onClick = { HermesThemes.pick(context, choice) },
                label = {
                    Text(stringResource(when (choice) {
                        Brightness.PHONE -> R.string.settings_brightness_phone
                        Brightness.LIGHT -> R.string.settings_brightness_light
                        Brightness.DARK -> R.string.settings_brightness_dark
                    }))
                }
            )
        }
        Text(stringResource(R.string.settings_theme_hint), style = MaterialTheme.typography.bodySmall)
    }
}
