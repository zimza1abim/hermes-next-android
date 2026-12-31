package com.hermeswebui.android.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.hermeswebui.android.R
import com.hermeswebui.android.data.ServerProfile
import com.hermeswebui.android.data.ServerType
import com.hermeswebui.android.server.ServerProfileRules
import com.hermeswebui.android.ui.ServerValidationUiState
import com.hermeswebui.android.webapp.WebappBackgroundSettings
import kotlin.math.roundToInt

private const val DefaultTailscalePackage = "com.tailscale.ipn"

data class VpnLaunchAppOption(
    val displayName: String,
    val packageName: String
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(
    initialServerUrl: String,
    isConfigured: Boolean,
    backgroundReconnectEnabled: Boolean,
    backgroundActivityFullTextEnabled: Boolean,
    reconnectPollIntervalSeconds: Int,
    requireVpnForTailscaleEnabled: Boolean,
    vpnLaunchPackageName: String,
    vpnLaunchAppOptions: List<VpnLaunchAppOption>,
    sseTransportEnabled: Boolean,
    sseSupportStatus: String?,
    blockScreenshotsEnabled: Boolean,
    appUpdateAlertsEnabled: Boolean,
    automaticAppUpdateChecksEnabled: Boolean,
    appUpdateChannelLabel: String,
    appUpdateStatus: String?,
    appUpdateReleaseUrl: String?,
    appUpdateDownloadUrl: String?,
    appUpdateInstallReady: Boolean,
    appUpdateReleaseNotes: String?,
    clientCertificateUri: String?,
    clientCertificatePassword: String?,
    webappBackground: WebappBackgroundSettings,
    serverValidation: ServerValidationUiState,
    appVersionLabel: String,
    serverProfiles: List<ServerProfile>,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    onShowWelcome: () -> Unit = {},
    onSetBackgroundReconnect: (Boolean) -> Unit,
    onSetBackgroundActivityFullTextEnabled: (Boolean) -> Unit,
    onSetReconnectPollIntervalSeconds: (Int) -> Unit,
    onSetRequireVpnForTailscaleEnabled: (Boolean) -> Unit,
    hasLegacyHttpAuthCredentials: Boolean = false,
    onForgetSavedHttpAuth: () -> Unit = {},
    browserSignInEnabled: Boolean = false,
    onSetBrowserSignInEnabled: (Boolean) -> Unit = {},
    onCopyBrowserSignInAssetLinks: () -> Unit = {},
    onSetVpnLaunchPackageName: (String) -> Unit,
    onSetSseTransportEnabled: (Boolean) -> Unit,
    onCheckSseSupport: () -> Unit,
    onCopySsePrompt: () -> Unit,
    onSetBlockScreenshotsEnabled: (Boolean) -> Unit,
    onSetWebappBackground: (WebappBackgroundSettings) -> Unit,
    onOpenNotificationChannel: (String?) -> Unit,
    onSetAppUpdateAlertsEnabled: (Boolean) -> Unit,
    onSetAutomaticAppUpdateChecksEnabled: (Boolean) -> Unit,
    onSetClientCertificateConfig: (String?, String?) -> Unit,
    onClearClientCertificateConfig: () -> Unit,
    onCheckAppUpdates: () -> Unit,
    onDownloadAppUpdate: () -> Unit,
    onOpenAppUpdateRelease: () -> Unit,
    onViewGithubIssues: () -> Unit,
    onNewGithubIssue: () -> Unit,
    onAddProfile: (String, String, ServerType) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onEditProfile: (String, String, String, ServerType) -> Unit,
    onEditCurrentServer: (String, String, ServerType) -> Unit,
    onSwitchProfile: (String) -> Unit,
    onReconnectCurrentServer: () -> Unit,
    onClearServerValidation: () -> Unit,
    modifier: Modifier = Modifier,
    batteryUnrestricted: Boolean = true,
    onOpenBatterySettings: () -> Unit = {},
    onOpenLatestReleaseNotes: () -> Unit = onOpenAppUpdateRelease,
) = com.hermeswebui.android.assistant.HermesTheme {
    BackHandler(onBack = onDismiss)

    var showAddProfileDialog by remember { mutableStateOf(false) }
    var profileToDelete by remember { mutableStateOf<ServerProfile?>(null) }
    var profileToEdit by remember { mutableStateOf<ServerProfile?>(null) }
    var editCurrentServerWithoutProfile by remember { mutableStateOf(false) }
    var showVpnAppPickerDialog by remember { mutableStateOf(false) }
    var showClientCertificateDialog by remember { mutableStateOf(false) }
    var showAdvancedConnectionOptions by rememberSaveable { mutableStateOf(false) }
    var draftCertificateUri by remember(clientCertificateUri, isConfigured) { mutableStateOf(clientCertificateUri ?: "") }
    var draftCertificatePassword by remember(clientCertificatePassword) { mutableStateOf(clientCertificatePassword ?: "") }
    var clientCertificatePickerError by remember { mutableStateOf<String?>(null) }
    var serverUrl by remember(initialServerUrl, isConfigured) {
        mutableStateOf(if (isConfigured) initialServerUrl else "")
    }
    val context = LocalContext.current
    // Read here: a callback has no say in when the texts change with the language.
    val certificateNotLasting = stringResource(R.string.cert_no_lasting_access)
    val certificateNoPicker = stringResource(R.string.cert_no_picker)
    val notificationsFailed = stringResource(R.string.settings_notifications_failed)
    val clientCertificatePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val hasPersistentReadAccess = runCatching {
                val alreadyPersisted = context.contentResolver.persistedUriPermissions.any { permission ->
                    permission.uri == uri && permission.isReadPermission
                }
                if (!alreadyPersisted) {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                true
            }.getOrDefault(false)
            if (hasPersistentReadAccess) {
                draftCertificateUri = uri.toString()
                clientCertificatePickerError = null
            } else {
                clientCertificatePickerError =
                    certificateNotLasting
            }
        }
    }

    // Derived theme colors kept local for readability
    val bgColor = MaterialTheme.colorScheme.background
    val surfaceColor = MaterialTheme.colorScheme.surface
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVar = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineVar = MaterialTheme.colorScheme.outlineVariant

    // ── Dialogs ──────────────────────────────────────────────────────────────
    if (showAddProfileDialog) {
        AddServerProfileDialog(
            existingProfiles = serverProfiles,
            onConfirm = { name, url, type -> onAddProfile(name, url, type); showAddProfileDialog = false },
            onDismiss = { showAddProfileDialog = false }
        )
    }
    profileToEdit?.let { editing ->
        EditProfileDialog(
            currentName = editing.name,
            currentUrl = editing.url,
            currentType = editing.serverType,
            onConfirm = { newName, newUrl, type ->
                onEditProfile(editing.id, newName, newUrl, type)
                profileToEdit = null
            },
            onDismiss = { profileToEdit = null }
        )
    }

    if (editCurrentServerWithoutProfile) {
        EditProfileDialog(
            currentName = stringResource(R.string.server_current),
            currentUrl = initialServerUrl,
            onConfirm = { name, newUrl, type ->
                onEditCurrentServer(name, newUrl, type)
                editCurrentServerWithoutProfile = false
            },
            onDismiss = { editCurrentServerWithoutProfile = false }
        )
    }
    profileToDelete?.let { deleting ->
        AlertDialog(
            onDismissRequest = { profileToDelete = null },
            title = { Text(stringResource(R.string.server_delete_title)) },
            text = { Text(stringResource(R.string.server_delete_text, deleting.name)) },
            dismissButton = {
                TextButton(onClick = { profileToDelete = null }) { Text(stringResource(R.string.common_cancel)) }
            },
            confirmButton = {
                TextButton(onClick = { onDeleteProfile(deleting.id); profileToDelete = null }) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }
    if (showVpnAppPickerDialog) {
        VpnAppPickerDialog(
            apps = vpnLaunchAppOptions,
            selectedPackageName = vpnLaunchPackageName,
            onSelect = { selectedPackageName ->
                onSetVpnLaunchPackageName(selectedPackageName)
                showVpnAppPickerDialog = false
            },
            onDismiss = { showVpnAppPickerDialog = false }
        )
    }
    if (showClientCertificateDialog) {
        ClientCertificateDialog(
            certificateUri = draftCertificateUri,
            certificatePassword = draftCertificatePassword,
            pickerError = clientCertificatePickerError,
            onCertificatePasswordChange = { draftCertificatePassword = it },
            onChooseCertificate = {
                clientCertificatePickerError = null
                runCatching { clientCertificatePicker.launch(arrayOf("*/*")) }
                    .onFailure {
                        clientCertificatePickerError = certificateNoPicker
                    }
            },
            onSave = {
                onSetClientCertificateConfig(
                    draftCertificateUri.trim().ifBlank { null },
                    draftCertificatePassword.ifBlank { null }
                )
                showClientCertificateDialog = false
            },
            onClear = {
                draftCertificateUri = ""
                draftCertificatePassword = ""
                onClearClientCertificateConfig()
                showClientCertificateDialog = false
            },
            onDismiss = {
                draftCertificateUri = clientCertificateUri ?: ""
                draftCertificatePassword = clientCertificatePassword ?: ""
                clientCertificatePickerError = null
                showClientCertificateDialog = false
            }
        )
    }

    // ── Full-screen settings surface ─────────────────────────────────────────
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = bgColor,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = onSurface
                    )
                },
                navigationIcon = {
                    Box(Modifier.padding(start = 8.dp, end = 4.dp)) {
                        com.hermeswebui.android.assistant.RoundIcon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.settings_back_cd), filled = true, onClick = onDismiss
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = bgColor,
                    scrolledContainerColor = bgColor,
                    titleContentColor = onSurface,
                    navigationIconContentColor = primaryColor,
                    actionIconContentColor = primaryColor
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bgColor)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(paddingValues)
        ) {
            if (!isConfigured) {
                // ── First-run: connect ────────────────────────────────────
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = stringResource(R.string.connect_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryColor
                    )
                    Text(
                        text = stringResource(R.string.connect_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = onSurfaceVar
                    )
                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = serverUrl,
                        onValueChange = {
                            serverUrl = it
                            onClearServerValidation()
                        },
                        singleLine = true,
                        label = { Text(stringResource(R.string.connect_url)) },
                        placeholder = { Text("https://hermes.example.com") },
                        supportingText = { Text(stringResource(R.string.connect_url_hint)) }
                    )
                    ServerValidationStatus(serverValidation = serverValidation)
                    Button(
                        onClick = { onSave(serverUrl.trim()) },
                        enabled = serverUrl.isNotBlank() && !serverValidation.isChecking,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = primaryColor,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(
                            if (serverValidation.isChecking) stringResource(R.string.connect_checking) else stringResource(R.string.connect_button),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                ServerSetupHelp(initiallyExpanded = true)
                WelcomeGuideEntry(onShowWelcome)
            } else {
                Spacer(modifier = Modifier.height(8.dp))

                // ── Servers ───────────────────────────────────────────────
                SectionHeader(stringResource(R.string.settings_servers))

                val activeProfile = remember(serverProfiles, initialServerUrl) {
                    serverProfiles.firstOrNull { it.isActive }
                        ?: serverProfiles.firstOrNull { ServerProfileRules.urlsMatch(it.url, initialServerUrl) }
                }
                val sortedProfiles = remember(serverProfiles, activeProfile) {
                    listOfNotNull(activeProfile) + serverProfiles.filter { it.id != activeProfile?.id }
                }

                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(surfaceColor)
                        .fillMaxWidth()
                ) {
                    Column {
                        if (sortedProfiles.isEmpty()) {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.server_current), maxLines = 1, color = onSurface) },
                                supportingContent = {
                                    Text(
                                        initialServerUrl,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = onSurfaceVar
                                    )
                                },
                                trailingContent = { ServerCurrentBadge() },
                                colors = ListItemDefaults.colors(containerColor = surfaceVariant),
                                modifier = Modifier.combinedClickable(
                                    onClick = onReconnectCurrentServer,
                                    onLongClick = { editCurrentServerWithoutProfile = true }
                                )
                            )
                        } else {
                            sortedProfiles.forEachIndexed { index, profile ->
                                val isCurrent = profile.id == activeProfile?.id
                                ListItem(
                                    headlineContent = {
                                        Text(
                                            profile.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isCurrent) primaryColor else onSurface
                                        )
                                    },
                                    supportingContent = {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                profile.url,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = onSurfaceVar
                                            )
                                            ServerTypeBadge(profile.effectiveServerType)
                                        }
                                    },
                                    trailingContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (isCurrent) ServerCurrentBadge()
                                            IconButton(onClick = { profileToDelete = profile }) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = stringResource(R.string.server_delete_cd, profile.name),
                                                    tint = onSurfaceVar
                                                )
                                            }
                                        }
                                    },
                                    colors = ListItemDefaults.colors(containerColor = surfaceVariant),
                                    modifier = Modifier
                                        .combinedClickable(
                                            onClick = {
                                                if (isCurrent) {
                                                    onReconnectCurrentServer()
                                                } else {
                                                    onSwitchProfile(profile.id)
                                                }
                                            },
                                            onLongClick = { profileToEdit = profile }
                                        )
                                        .alpha(if (isCurrent) 1f else 0.85f)
                                )
                                if (index < sortedProfiles.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = outlineVar.copy(alpha = 0.5f)
                                    )
                                }
                            }
                        }

                        // Add server row
                        HorizontalDivider(color = outlineVar.copy(alpha = 0.5f))
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.server_add), color = primaryColor, fontWeight = FontWeight.Medium)
                            },
                            leadingContent = {
                                Icon(Icons.Default.Add, contentDescription = null, tint = primaryColor)
                            },
                            colors = ListItemDefaults.colors(containerColor = surfaceColor),
                            modifier = Modifier.clickable { showAddProfileDialog = true }
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.server_row_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = onSurfaceVar.copy(alpha = 0.7f),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                )
                if (serverValidation.isChecking || !serverValidation.message.isNullOrBlank()) {
                    ServerValidationStatus(
                        serverValidation = serverValidation,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                ServerSetupHelp(initiallyExpanded = false)
                WelcomeGuideEntry(onShowWelcome)
                Spacer(modifier = Modifier.height(20.dp))

                // ── Application ───────────────────────────────────────────
                SectionHeader(stringResource(R.string.settings_notifications))

                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(surfaceColor)
                        .fillMaxWidth()
                ) {
                    Column {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.settings_android_notifications), color = onSurface) },
                            supportingContent = {
                                Text(
                                    stringResource(R.string.settings_android_notifications_detail),
                                    color = onSurfaceVar
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = surfaceColor),
                            modifier = Modifier.clickable {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    )
                                }.onFailure {
                                    android.widget.Toast.makeText(
                                        context,
                                        notificationsFailed,
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                        HorizontalDivider(color = outlineVar.copy(alpha = 0.5f))
                        ListItem(
                            headlineContent = {
                                Text(
                                    stringResource(R.string.settings_while_open),
                                    color = onSurface,
                                    fontWeight = FontWeight.Medium
                                )
                            },
                            supportingContent = {
                                Text(
                                    stringResource(R.string.settings_while_open_detail),
                                    color = onSurfaceVar,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            trailingContent = {
                                Switch(
                                    checked = backgroundReconnectEnabled,
                                    onCheckedChange = onSetBackgroundReconnect,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                        checkedTrackColor = primaryColor,
                                        uncheckedThumbColor = onSurfaceVar,
                                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = surfaceColor),
                            modifier = Modifier.clickable {
                                onSetBackgroundReconnect(!backgroundReconnectEnabled)
                            }
                        )

                        HorizontalDivider(color = outlineVar.copy(alpha = 0.5f))

                        ListItem(
                            headlineContent = {
                                Text(
                                    stringResource(R.string.settings_lock_text),
                                    color = onSurface,
                                    fontWeight = FontWeight.Medium
                                )
                            },
                            supportingContent = {
                                Text(
                                    stringResource(R.string.settings_lock_text_detail),
                                    color = onSurfaceVar,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            trailingContent = {
                                Switch(
                                    checked = backgroundActivityFullTextEnabled,
                                    onCheckedChange = onSetBackgroundActivityFullTextEnabled,
                                    enabled = backgroundReconnectEnabled,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                        checkedTrackColor = primaryColor,
                                        uncheckedThumbColor = onSurfaceVar,
                                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = surfaceColor),
                            modifier = Modifier
                                .alpha(if (backgroundReconnectEnabled) 1f else 0.55f)
                                .clickable(enabled = backgroundReconnectEnabled) {
                                    onSetBackgroundActivityFullTextEnabled(!backgroundActivityFullTextEnabled)
                                }
                        )

                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // ── Connection ────────────────────────────────────────────
                SectionHeader(stringResource(R.string.settings_connection))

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
                                Text(
                                    stringResource(R.string.settings_require_vpn),
                                    color = onSurface,
                                    fontWeight = FontWeight.Medium
                                )
                            },
                            supportingContent = {
                                Text(
                                    stringResource(R.string.settings_require_vpn_detail),
                                    color = onSurfaceVar,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            trailingContent = {
                                Switch(
                                    checked = requireVpnForTailscaleEnabled,
                                    onCheckedChange = onSetRequireVpnForTailscaleEnabled,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                        checkedTrackColor = primaryColor,
                                        uncheckedThumbColor = onSurfaceVar,
                                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = surfaceColor),
                            modifier = Modifier.clickable {
                                onSetRequireVpnForTailscaleEnabled(!requireVpnForTailscaleEnabled)
                            }
                        )

                        if (requireVpnForTailscaleEnabled) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val selectedVpnApp = remember(vpnLaunchAppOptions, vpnLaunchPackageName) {
                                    vpnLaunchAppOptions.firstOrNull {
                                        it.packageName.equals(vpnLaunchPackageName, ignoreCase = true)
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.vpn_app),
                                    color = onSurface,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                OutlinedTextField(
                                    value = vpnLaunchPackageName,
                                    onValueChange = onSetVpnLaunchPackageName,
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text(stringResource(R.string.vpn_package)) }
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { showVpnAppPickerDialog = true },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(stringResource(R.string.vpn_choose))
                                    }
                                    TextButton(
                                        onClick = { onSetVpnLaunchPackageName(DefaultTailscalePackage) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(stringResource(R.string.vpn_use_tailscale))
                                    }
                                }
                                if (selectedVpnApp != null) {
                                    Text(
                                        text = stringResource(R.string.vpn_selected, selectedVpnApp.displayName),
                                        color = onSurfaceVar.copy(alpha = 0.88f),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = outlineVar.copy(alpha = 0.5f))

                        if (hasLegacyHttpAuthCredentials) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.auth_saved_inactive),
                                    color = onSurfaceVar,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onForgetSavedHttpAuth) {
                                    Text(stringResource(R.string.auth_forget_saved))
                                }
                            }
                            HorizontalDivider(color = outlineVar.copy(alpha = 0.5f))
                        }

                        ListItem(
                            headlineContent = {
                                Text(
                                    stringResource(R.string.auth_chrome),
                                    color = onSurface,
                                    fontWeight = FontWeight.Medium
                                )
                            },
                            supportingContent = {
                                Text(
                                    stringResource(R.string.auth_chrome_detail),
                                    color = onSurfaceVar,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            trailingContent = {
                                Switch(
                                    checked = browserSignInEnabled,
                                    onCheckedChange = onSetBrowserSignInEnabled,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                        checkedTrackColor = primaryColor,
                                        uncheckedThumbColor = onSurfaceVar,
                                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = surfaceColor),
                            modifier = Modifier.clickable {
                                onSetBrowserSignInEnabled(!browserSignInEnabled)
                            }
                        )

                        if (browserSignInEnabled) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.auth_publish_at),
                                    color = onSurfaceVar,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onCopyBrowserSignInAssetLinks) {
                                    Text(stringResource(R.string.auth_copy_assetlinks))
                                }
                            }
                        }

                        HorizontalDivider(color = outlineVar.copy(alpha = 0.5f))

                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.conn_advanced), fontWeight = FontWeight.Medium)
                            },
                            supportingContent = {
                                Text(
                                    stringResource(R.string.conn_advanced_detail),
                                    color = onSurfaceVar,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = if (showAdvancedConnectionOptions) {
                                        Icons.Default.ExpandLess
                                    } else {
                                        Icons.Default.ExpandMore
                                    },
                                    contentDescription = if (showAdvancedConnectionOptions) {
                                        stringResource(R.string.conn_advanced_collapse)
                                    } else {
                                        stringResource(R.string.conn_advanced_expand)
                                    },
                                    tint = onSurfaceVar
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = surfaceColor),
                            modifier = Modifier.clickable {
                                showAdvancedConnectionOptions = !showAdvancedConnectionOptions
                            }
                        )

                        if (showAdvancedConnectionOptions) Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.conn_interval),
                                color = onSurface,
                                fontWeight = FontWeight.Medium,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = pluralStringResource(
                                    R.plurals.reconnect_settings_polling_interval,
                                    reconnectPollIntervalSeconds,
                                    reconnectPollIntervalSeconds
                                ),
                                color = onSurfaceVar,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(
                                value = reconnectPollIntervalSeconds.toFloat(),
                                onValueChange = { value ->
                                    onSetReconnectPollIntervalSeconds(value.roundToInt())
                                },
                                valueRange = 1f..10f,
                                steps = 8,
                                colors = androidx.compose.material3.SliderDefaults.colors(
                                    thumbColor = primaryColor,
                                    activeTrackColor = primaryColor,
                                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                )
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { onSetReconnectPollIntervalSeconds(1) }) {
                                    Text(stringResource(R.string.conn_interval_reset))
                                }
                            }
                            Text(
                                text = stringResource(R.string.conn_interval_detail),
                                color = onSurfaceVar.copy(alpha = 0.75f),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = stringResource(R.string.conn_interval_advice),
                                color = onSurfaceVar.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (reconnectPollIntervalSeconds >= 6) {
                                Text(
                                    text = stringResource(R.string.conn_interval_long),
                                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            HorizontalDivider(color = outlineVar.copy(alpha = 0.35f))
                            Spacer(modifier = Modifier.height(2.dp))

                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = stringResource(R.string.conn_sse),
                                        color = onSurface,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = stringResource(R.string.conn_sse_detail),
                                        color = onSurfaceVar,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                trailingContent = {
                                    Switch(
                                        checked = sseTransportEnabled,
                                        onCheckedChange = onSetSseTransportEnabled,
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                            checkedTrackColor = primaryColor,
                                            uncheckedThumbColor = onSurfaceVar,
                                            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                        )
                                    )
                                },
                                colors = ListItemDefaults.colors(containerColor = surfaceColor),
                                modifier = Modifier.clickable {
                                    onSetSseTransportEnabled(!sseTransportEnabled)
                                }
                            )
                            Text(
                                text = stringResource(R.string.conn_sse_note),
                                color = onSurfaceVar.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onCheckSseSupport,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.conn_sse_check))
                                }
                                OutlinedButton(
                                    onClick = onCopySsePrompt,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.conn_sse_copy))
                                }
                            }
                            if (!sseSupportStatus.isNullOrBlank()) {
                                val statusColor = when {
                                    sseSupportStatus.startsWith("✅") -> com.hermeswebui.android.assistant.Ink.Green
                                    sseSupportStatus.startsWith("Info:") -> onSurfaceVar.copy(alpha = 0.9f)
                                    sseSupportStatus.startsWith("❔") -> onSurfaceVar.copy(alpha = 0.82f)
                                    sseSupportStatus.startsWith("❌") -> MaterialTheme.colorScheme.error
                                    else -> onSurfaceVar.copy(alpha = 0.72f)
                                }
                                Text(
                                    text = sseSupportStatus,
                                    color = statusColor,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                WebappNotificationsSection(
                    settings = webappBackground,
                    onChange = onSetWebappBackground,
                    onOpenChannel = onOpenNotificationChannel,
                    batteryUnrestricted = batteryUnrestricted,
                    onOpenBatterySettings = onOpenBatterySettings
                )

                Spacer(modifier = Modifier.height(16.dp))

                // ── Privacy ───────────────────────────────────────────────
                SectionHeader(stringResource(R.string.settings_privacy))

                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(surfaceColor)
                        .fillMaxWidth()
                ) {
                    ListItem(
                        headlineContent = {
                            Text(stringResource(R.string.settings_block_screenshots), fontWeight = FontWeight.Medium)
                        },
                        supportingContent = {
                            Text(
                                stringResource(R.string.settings_block_screenshots_detail),
                                color = onSurfaceVar,
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = blockScreenshotsEnabled,
                                onCheckedChange = onSetBlockScreenshotsEnabled,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    uncheckedThumbColor = onSurfaceVar,
                                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                )
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = surfaceColor),
                        modifier = Modifier.clickable {
                            onSetBlockScreenshotsEnabled(!blockScreenshotsEnabled)
                        }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // ── Troubleshooting ────────────────────────────────────────
                SectionHeader(stringResource(R.string.settings_troubleshooting))

                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(surfaceColor)
                        .fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onViewGithubIssues,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null)
                            Text(stringResource(R.string.settings_view_issues), modifier = Modifier.padding(start = 8.dp))
                        }
                        Button(
                            onClick = onNewGithubIssue,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.BugReport, contentDescription = null)
                            Text(stringResource(R.string.settings_report_issue), modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                AdvancedSettingsSection(
                    clientCertificateConfigured = !clientCertificateUri.isNullOrBlank(),
                    onOpenClientCertificate = {
                        draftCertificateUri = clientCertificateUri ?: ""
                        draftCertificatePassword = clientCertificatePassword ?: ""
                        clientCertificatePickerError = null
                        showClientCertificateDialog = true
                    }
                )

                Spacer(modifier = Modifier.height(16.dp))

                SectionHeader(stringResource(R.string.settings_appearance))
                Surface(
                    modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = surfaceColor
                ) {
                    Column {
                        ThemePicker()
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                AboutSettingsSection(
                    appVersionLabel = appVersionLabel,
                    appUpdateChannelLabel = appUpdateChannelLabel
                )

                Spacer(modifier = Modifier.height(16.dp))

                UpdatesSettingsSection(
                    appUpdateAlertsEnabled = appUpdateAlertsEnabled,
                    automaticAppUpdateChecksEnabled = automaticAppUpdateChecksEnabled,
                    appUpdateChannelLabel = appUpdateChannelLabel,
                    appUpdateStatus = appUpdateStatus,
                    appUpdateReleaseUrl = appUpdateReleaseUrl,
                    appUpdateDownloadUrl = appUpdateDownloadUrl,
                    appUpdateInstallReady = appUpdateInstallReady,
                    appUpdateReleaseNotes = appUpdateReleaseNotes,
                    onSetAppUpdateAlertsEnabled = onSetAppUpdateAlertsEnabled,
                    onSetAutomaticAppUpdateChecksEnabled = onSetAutomaticAppUpdateChecksEnabled,
                    onCheckAppUpdates = onCheckAppUpdates,
                    onDownloadAppUpdate = onDownloadAppUpdate,
                    onOpenAppUpdateRelease = onOpenAppUpdateRelease,
                    onOpenLatestReleaseNotes = onOpenLatestReleaseNotes
                )

                Spacer(modifier = Modifier.height(32.dp))
            }

            if (!isConfigured) {
                Text(
                    text = appVersionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = onSurfaceVar.copy(alpha = 0.75f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ClientCertificateDialog(
    certificateUri: String,
    certificatePassword: String,
    pickerError: String?,
    onCertificatePasswordChange: (String) -> Unit,
    onChooseCertificate: () -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var passwordVisible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cert_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.cert_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = certificateUri,
                    onValueChange = {},
                    modifier = Modifier.fillMaxWidth(),
                    readOnly = true,
                    singleLine = true,
                    label = { Text(stringResource(R.string.cert_file)) },
                    placeholder = { Text(stringResource(R.string.cert_none)) }
                )
                OutlinedButton(onClick = onChooseCertificate, modifier = Modifier.fillMaxWidth()) {
                    Text(if (certificateUri.isBlank()) stringResource(R.string.cert_choose) else stringResource(R.string.cert_choose_other))
                }
                if (!pickerError.isNullOrBlank()) {
                    Text(
                        text = pickerError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                OutlinedTextField(
                    value = certificatePassword,
                    onValueChange = onCertificatePasswordChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.cert_password)) },
                    placeholder = { Text(stringResource(R.string.common_optional)) },
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) {
                                    Icons.Default.VisibilityOff
                                } else {
                                    Icons.Default.Visibility
                                },
                                contentDescription = if (passwordVisible) stringResource(R.string.password_hide) else stringResource(R.string.password_show)
                            )
                        }
                    }
                )
                if (certificateUri.isNotBlank()) {
                    OutlinedButton(onClick = onClear, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.cert_remove), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
        confirmButton = {
            Button(onClick = onSave, enabled = certificateUri.isNotBlank()) {
                Text(stringResource(R.string.common_save))
            }
        }
    )
}

@Composable
private fun VpnAppPickerDialog(
    apps: List<VpnLaunchAppOption>,
    selectedPackageName: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val normalizedQuery = query.trim().lowercase()
    val filteredApps = remember(apps, normalizedQuery) {
        if (normalizedQuery.isBlank()) {
            apps
        } else {
            apps.filter { app ->
                app.displayName.contains(normalizedQuery, ignoreCase = true) ||
                    app.packageName.contains(normalizedQuery, ignoreCase = true)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vpn_picker_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.vpn_picker_search)) }
                )
                if (filteredApps.isEmpty()) {
                    Text(
                        text = stringResource(R.string.vpn_picker_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        itemsIndexed(
                            items = filteredApps,
                            key = { _, app -> app.packageName }
                        ) { index, app ->
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = app.displayName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = app.packageName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                trailingContent = {
                                    if (app.packageName.equals(selectedPackageName, ignoreCase = true)) {
                                        Text(
                                            text = stringResource(R.string.common_selected),
                                            color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable { onSelect(app.packageName) }
                            )
                            if (index < filteredApps.lastIndex) {
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        }
    )
}

@Composable
private fun ServerValidationStatus(
    serverValidation: ServerValidationUiState,
    modifier: Modifier = Modifier
) {
    val message = serverValidation.message
    if (!serverValidation.isChecking && message.isNullOrBlank()) return

    val containerColor = if (serverValidation.isError) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
    }
    val contentColor = if (serverValidation.isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(containerColor)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        if (serverValidation.isChecking) {
            CircularProgressIndicator(
                modifier = Modifier.height(18.dp),
                strokeWidth = 2.dp,
                color = contentColor
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = message ?: stringResource(R.string.server_checking),
                color = contentColor,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (serverValidation.isError) FontWeight.Medium else FontWeight.Normal
            )
            val details = serverValidation.details
            if (!details.isNullOrBlank()) {
                Text(
                    text = details,
                    color = contentColor.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                    )
                )
            }
        }
    }
}

@Composable
internal fun SectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 10.dp)
    )
}

@Composable
internal fun ServerCurrentBadge() {
    Surface(
        shape = androidx.compose.foundation.shape.CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Text(
            text = stringResource(R.string.server_current_short),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun EditProfileDialog(
    currentName: String,
    currentUrl: String,
    onConfirm: (String, String, ServerType) -> Unit,
    onDismiss: () -> Unit,
    currentType: ServerType = ServerType.UNSPECIFIED
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    var url by remember(currentUrl) { mutableStateOf(currentUrl) }
    var type by remember(currentType) { mutableStateOf(currentType) }
    val trimmedName = name.trim()
    val trimmedUrl = url.trim()
    val isValidUrl = trimmedUrl.isNotEmpty() && (trimmedUrl.startsWith("http://") || trimmedUrl.startsWith("https://"))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.server_edit)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.server_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.server_url)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = {
                        Text(
                            if (!isValidUrl && url.isNotBlank()) stringResource(R.string.server_url_invalid)
                            else stringResource(R.string.server_url_hint)
                        )
                    },
                    isError = !isValidUrl && url.isNotBlank()
                )
                ServerTypePicker(type) { type = it }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
        confirmButton = {
            Button(
                onClick = { if (trimmedName.isNotEmpty() && isValidUrl) onConfirm(trimmedName, trimmedUrl, type) },
                enabled = trimmedName.isNotEmpty() && isValidUrl
            ) { Text(stringResource(R.string.common_save)) }
        }
    )
}

@Composable
internal fun AddServerProfileDialog(
    existingProfiles: List<ServerProfile>,
    onConfirm: (String, String, ServerType) -> Unit,
    onDismiss: () -> Unit
) {
    var profileName by remember { mutableStateOf("") }
    var profileUrl by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ServerType.UNSPECIFIED) }
    val trimmedName = profileName.trim()
    val trimmedUrl = profileUrl.trim()
    val isValidUrl = trimmedUrl.isNotBlank() &&
        (trimmedUrl.startsWith("http://") || trimmedUrl.startsWith("https://"))
    val isDuplicateUrl = existingProfiles.any {
        ServerProfileRules.urlsMatch(it.url, trimmedUrl)
    }
    val isDuplicateName = trimmedName.isNotBlank() &&
        existingProfiles.any { it.name.trim().equals(trimmedName, ignoreCase = true) }
    val canSubmit = isValidUrl && !isDuplicateUrl && !isDuplicateName

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.server_add)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = profileUrl,
                    onValueChange = { profileUrl = it },
                    label = { Text(stringResource(R.string.server_url)) },
                    placeholder = { Text("https://hermes.example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = {
                        Text(
                            if (!isValidUrl && trimmedUrl.isNotBlank()) stringResource(R.string.server_url_invalid)
                            else if (isDuplicateUrl) stringResource(R.string.server_url_exists)
                            else stringResource(R.string.server_url_hint)
                        )
                    },
                    isError = (!isValidUrl && trimmedUrl.isNotBlank()) || isDuplicateUrl
                )
                OutlinedTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    label = { Text(stringResource(R.string.server_name_optional)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = {
                        Text(
                            if (isDuplicateName) stringResource(R.string.server_name_exists)
                            else stringResource(R.string.server_name_hint)
                        )
                    },
                    isError = isDuplicateName
                )
                ServerTypePicker(type) { type = it }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
        confirmButton = {
            Button(
                onClick = { if (canSubmit) { onConfirm(trimmedName.ifBlank { trimmedUrl }, trimmedUrl, type); onDismiss() } },
                enabled = canSubmit
            ) { Text(stringResource(R.string.common_add)) }
        }
    )
}
