package com.hermeswebui.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import com.hermeswebui.android.webapp.GatewayAlertKind
import com.hermeswebui.android.webapp.WebappBackgroundSettings

@Composable
internal fun UpdatesSettingsSection(
    appUpdateAlertsEnabled: Boolean,
    automaticAppUpdateChecksEnabled: Boolean,
    appUpdateChannelLabel: String,
    appUpdateStatus: String?,
    appUpdateReleaseUrl: String?,
    appUpdateDownloadUrl: String?,
    appUpdateInstallReady: Boolean,
    appUpdateReleaseNotes: String?,
    onSetAppUpdateAlertsEnabled: (Boolean) -> Unit,
    onSetAutomaticAppUpdateChecksEnabled: (Boolean) -> Unit,
    onCheckAppUpdates: () -> Unit,
    onDownloadAppUpdate: () -> Unit,
    onOpenAppUpdateRelease: () -> Unit,
    onOpenLatestReleaseNotes: () -> Unit
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant

    SectionHeader(stringResource(R.string.update_section))
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(surfaceColor)
            .fillMaxWidth()
    ) {
        Column {
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.update_alerts), color = onSurface, fontWeight = FontWeight.Medium)
                },
                supportingContent = {
                    Text(
                        stringResource(R.string.update_alerts_detail, appUpdateChannelLabel),
                        color = onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                trailingContent = {
                    Switch(
                        checked = appUpdateAlertsEnabled,
                        onCheckedChange = onSetAppUpdateAlertsEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = primaryColor,
                            uncheckedThumbColor = onSurfaceVariant,
                            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                    )
                },
                colors = ListItemDefaults.colors(containerColor = surfaceColor),
                modifier = Modifier.clickable {
                    onSetAppUpdateAlertsEnabled(!appUpdateAlertsEnabled)
                }
            )

            HorizontalDivider(color = outlineVariant.copy(alpha = 0.5f))

            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.update_auto), color = onSurface, fontWeight = FontWeight.Medium)
                },
                supportingContent = {
                    Text(
                        stringResource(R.string.update_auto_detail),
                        color = onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                trailingContent = {
                    Switch(
                        checked = automaticAppUpdateChecksEnabled,
                        onCheckedChange = onSetAutomaticAppUpdateChecksEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = primaryColor,
                            uncheckedThumbColor = onSurfaceVariant,
                            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                    )
                },
                colors = ListItemDefaults.colors(containerColor = surfaceColor),
                modifier = Modifier.clickable {
                    onSetAutomaticAppUpdateChecksEnabled(!automaticAppUpdateChecksEnabled)
                }
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isPlayUpdateReady = appUpdateReleaseUrl?.startsWith("play://") == true
                val primaryActionLabel = when {
                    appUpdateInstallReady -> stringResource(R.string.update_install)
                    !appUpdateDownloadUrl.isNullOrBlank() -> stringResource(R.string.update_download)
                    isPlayUpdateReady -> stringResource(R.string.update_now)
                    else -> stringResource(R.string.update_check)
                }
                val primaryAction: () -> Unit = when {
                    appUpdateInstallReady || !appUpdateDownloadUrl.isNullOrBlank() -> onDownloadAppUpdate
                    isPlayUpdateReady -> onOpenAppUpdateRelease
                    else -> onCheckAppUpdates
                }

                if (appUpdateInstallReady || !appUpdateDownloadUrl.isNullOrBlank() || isPlayUpdateReady) {
                    Button(
                        onClick = primaryAction,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (appUpdateInstallReady) Color(0xFFC62828) else Color(0xFF2E7D32),
                            // The two grounds are the same in every theme, and so is what is written on them.
                            contentColor = Color.White
                        )
                    ) {
                        Text(primaryActionLabel)
                    }
                } else {
                    OutlinedButton(onClick = primaryAction, modifier = Modifier.fillMaxWidth()) {
                        Text(primaryActionLabel)
                    }
                }

                if (!appUpdateStatus.isNullOrBlank()) {
                    Text(
                        text = appUpdateStatus,
                        color = onSurfaceVariant.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (!appUpdateReleaseNotes.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.update_whats_new),
                        color = onSurface,
                        fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        text = appUpdateReleaseNotes,
                        color = onSurfaceVariant.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                OutlinedButton(onClick = onOpenLatestReleaseNotes, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.update_release_notes))
                }
            }
        }
    }
}

@Composable
internal fun AdvancedSettingsSection(
    clientCertificateConfigured: Boolean,
    onOpenClientCertificate: () -> Unit
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    SectionHeader(stringResource(R.string.settings_advanced))
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(surfaceColor)
            .fillMaxWidth()
    ) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.cert_title), fontWeight = FontWeight.Medium) },
            supportingContent = {
                Text(
                    if (clientCertificateConfigured) {
                        stringResource(R.string.cert_configured)
                    } else {
                        stringResource(R.string.cert_not_configured)
                    },
                    color = onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            },
            trailingContent = {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = onSurfaceVariant
                )
            },
            colors = ListItemDefaults.colors(containerColor = surfaceColor),
            modifier = Modifier.clickable(onClick = onOpenClientCertificate)
        )
    }
}

@Composable
internal fun AboutSettingsSection(appVersionLabel: String, appUpdateChannelLabel: String) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    SectionHeader(stringResource(R.string.settings_about))
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(surfaceColor)
            .fillMaxWidth()
    ) {
        ListItem(
            headlineContent = { Text("Hermes Next", fontWeight = FontWeight.Medium) },
            supportingContent = {
                Text(
                    stringResource(R.string.settings_about_version, appVersionLabel, appUpdateChannelLabel),
                    color = onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            },
            colors = ListItemDefaults.colors(containerColor = surfaceColor)
        )
    }
}
/**
 * Official Webapp background settings. The alert rows and their Android channels both come from
 * [GatewayAlertKind], so a new kind appears here without another edit.
 */
@Composable
internal fun WebappNotificationsSection(
    settings: WebappBackgroundSettings,
    onChange: (WebappBackgroundSettings) -> Unit,
    onOpenChannel: (String?) -> Unit,
    batteryUnrestricted: Boolean,
    onOpenBatterySettings: () -> Unit
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant

    // Not "Notifications": that section, above, is about the messages of the WebUI.
    SectionHeader(stringResource(R.string.alerts_section))
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(surfaceColor)
            .fillMaxWidth()
    ) {
        Column {
            WebappSwitchRow(
                title = stringResource(R.string.alerts_stay),
                summary = stringResource(R.string.alerts_stay_detail),
                checked = settings.keepAlive,
                onCheckedChange = { onChange(settings.copy(keepAlive = it)) }
            )
            HorizontalDivider(color = outlineVariant.copy(alpha = 0.5f))
            ListItem(
                headlineContent = { Text(stringResource(R.string.alerts_battery), fontWeight = FontWeight.Medium) },
                supportingContent = {
                    Text(
                        if (batteryUnrestricted) {
                            stringResource(R.string.alerts_battery_on)
                        } else {
                            stringResource(R.string.alerts_battery_off)
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                trailingContent = { Icon(Icons.Filled.ChevronRight, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = surfaceColor),
                modifier = Modifier.clickable(onClick = onOpenBatterySettings)
            )
            HorizontalDivider(color = outlineVariant.copy(alpha = 0.5f))
            WebappSwitchRow(
                title = stringResource(R.string.alerts_preview),
                summary = stringResource(R.string.alerts_preview_detail),
                checked = settings.showPreview,
                onCheckedChange = { onChange(settings.copy(showPreview = it)) }
            )
            GatewayAlertKind.entries.forEach { kind ->
                HorizontalDivider(color = outlineVariant.copy(alpha = 0.5f))
                WebappSwitchRow(
                    title = stringResource(kind.label),
                    summary = stringResource(kind.summary),
                    checked = settings.isEnabled(kind),
                    onCheckedChange = { enabled ->
                        onChange(settings.copy(disabled = if (enabled) settings.disabled - kind else settings.disabled + kind))
                    },
                    onOpenChannel = { onOpenChannel(kind.channelId) }
                )
            }
            HorizontalDivider(color = outlineVariant.copy(alpha = 0.5f))
            ListItem(
                headlineContent = { Text(stringResource(R.string.alerts_android), fontWeight = FontWeight.Medium) },
                supportingContent = {
                    Text(
                        stringResource(R.string.alerts_android_detail),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                trailingContent = { Icon(Icons.Filled.ChevronRight, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = surfaceColor),
                modifier = Modifier.clickable { onOpenChannel(null) }
            )
        }
    }
}

@Composable
private fun WebappSwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpenChannel: (() -> Unit)? = null
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    ListItem(
        headlineContent = { Text(title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(summary, color = onSurfaceVariant, style = MaterialTheme.typography.bodySmall) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onOpenChannel != null) {
                    IconButton(onClick = onOpenChannel) {
                        Icon(Icons.Filled.Notifications, contentDescription = stringResource(R.string.alerts_sound_cd, title))
                    }
                }
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                )
            }
        },
        colors = ListItemDefaults.colors(containerColor = surfaceColor),
        modifier = Modifier.clickable { onCheckedChange(!checked) }
    )
}
