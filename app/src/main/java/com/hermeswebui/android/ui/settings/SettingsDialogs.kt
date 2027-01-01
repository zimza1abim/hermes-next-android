package com.hermeswebui.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.Ink
import com.hermeswebui.android.assistant.InkDialog
import com.hermeswebui.android.assistant.InkField
import com.hermeswebui.android.assistant.InkType
import com.hermeswebui.android.assistant.PillButton
import com.hermeswebui.android.assistant.RoundIcon
import com.hermeswebui.android.data.ServerProfile
import com.hermeswebui.android.data.ServerType
import com.hermeswebui.android.server.ServerProfileRules

/** A question or a form over Settings, on the same card as over the chats. */
@Composable
internal fun SettingsDialog(
    title: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    ready: Boolean = true,
    danger: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) = InkDialog(onDismiss) {
    Text(title, style = InkType.Title)
    content()
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(stringResource(R.string.common_cancel), filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
        PillButton(confirm, filled = true, modifier = Modifier.weight(1f), danger = danger, enabled = ready, onClick = onConfirm)
    }
}

private fun isWebAddress(address: String) = address.startsWith("http://") || address.startsWith("https://")

@Composable
internal fun EditProfileDialog(
    currentName: String,
    currentUrl: String,
    onConfirm: (String, String, ServerType) -> Unit,
    onDismiss: () -> Unit,
    currentType: ServerType = ServerType.UNSPECIFIED,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    var url by remember(currentUrl) { mutableStateOf(currentUrl) }
    var type by remember(currentType) { mutableStateOf(currentType) }
    val address = url.trim()
    val wrong = address.isNotEmpty() && !isWebAddress(address)
    SettingsDialog(
        stringResource(R.string.server_edit), stringResource(R.string.common_save), onDismiss = onDismiss,
        ready = name.isNotBlank() && isWebAddress(address), onConfirm = { onConfirm(name.trim(), address, type) },
    ) {
        InkField(name, { name = it }, stringResource(R.string.server_name))
        InkField(
            url, { url = it }, stringResource(R.string.server_url), keyboard = KeyboardType.Uri, wrong = wrong,
            note = stringResource(if (wrong) R.string.server_url_invalid else R.string.server_url_hint),
        )
        ServerTypePicker(type) { type = it }
    }
}

@Composable
internal fun AddServerProfileDialog(
    existingProfiles: List<ServerProfile>,
    onConfirm: (String, String, ServerType) -> Unit,
    onDismiss: () -> Unit,
) {
    var profileName by remember { mutableStateOf("") }
    var profileUrl by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ServerType.UNSPECIFIED) }
    val name = profileName.trim()
    val address = profileUrl.trim()
    val wrong = address.isNotEmpty() && !isWebAddress(address)
    val known = existingProfiles.any { ServerProfileRules.urlsMatch(it.url, address) }
    val taken = name.isNotEmpty() && existingProfiles.any { it.name.trim().equals(name, ignoreCase = true) }
    SettingsDialog(
        stringResource(R.string.server_add), stringResource(R.string.common_add), onDismiss = onDismiss,
        ready = isWebAddress(address) && !known && !taken, onConfirm = { onConfirm(name.ifBlank { address }, address, type); onDismiss() },
    ) {
        InkField(
            profileUrl, { profileUrl = it }, stringResource(R.string.server_url), hint = "https://hermes.example.com", keyboard = KeyboardType.Uri, wrong = wrong || known,
            note = stringResource(if (wrong) R.string.server_url_invalid else if (known) R.string.server_url_exists else R.string.server_url_hint),
        )
        InkField(
            profileName, { profileName = it }, stringResource(R.string.server_name_optional), wrong = taken,
            note = stringResource(if (taken) R.string.server_name_exists else R.string.server_name_hint),
        )
        ServerTypePicker(type) { type = it }
    }
}

@Composable
internal fun ClientCertificateDialog(
    certificateUri: String,
    certificatePassword: String,
    pickerError: String?,
    onCertificatePasswordChange: (String) -> Unit,
    onChooseCertificate: () -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    val picked = certificateUri.isNotBlank()
    SettingsDialog(stringResource(R.string.cert_title), stringResource(R.string.common_save), onConfirm = onSave, onDismiss = onDismiss, ready = picked) {
        Text(stringResource(R.string.cert_detail), style = InkType.Label)
        InkField(certificateUri, {}, stringResource(R.string.cert_file), hint = stringResource(R.string.cert_none), readOnly = true)
        PillButton(stringResource(if (picked) R.string.cert_choose_other else R.string.cert_choose), filled = false, modifier = Modifier.fillMaxWidth(), onClick = onChooseCertificate)
        if (!pickerError.isNullOrBlank()) Text(pickerError, style = InkType.Label.copy(color = Ink.Red))
        InkField(
            certificatePassword, onCertificatePasswordChange, stringResource(R.string.cert_password), hint = stringResource(R.string.common_optional),
            secret = !shown, keyboard = KeyboardType.Password,
            trailing = { RoundIcon(if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, stringResource(if (shown) R.string.password_hide else R.string.password_show)) { shown = !shown } },
        )
        if (picked) PillButton(stringResource(R.string.cert_remove), filled = false, danger = true, modifier = Modifier.fillMaxWidth(), onClick = onClear)
    }
}

@Composable
internal fun VpnAppPickerDialog(apps: List<VpnLaunchAppOption>, selectedPackageName: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val needle = query.trim()
    val shown = remember(apps, needle) { apps.filter { needle.isEmpty() || it.displayName.contains(needle, ignoreCase = true) || it.packageName.contains(needle, ignoreCase = true) } }
    InkDialog(onDismiss) {
        Text(stringResource(R.string.vpn_picker_title), style = InkType.Title)
        InkField(query, { query = it }, stringResource(R.string.vpn_picker_search))
        if (shown.isEmpty()) Text(stringResource(R.string.vpn_picker_none), style = InkType.Label)
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
            items(shown, key = { it.packageName }) { app ->
                val picked = app.packageName.equals(selectedPackageName, ignoreCase = true)
                Row(
                    Modifier.fillMaxWidth().selectable(picked, role = Role.RadioButton) { onSelect(app.packageName) }.heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(app.displayName, style = InkType.Row, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(app.packageName, style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (picked) Icon(Icons.Rounded.Check, null, tint = Ink.Text, modifier = Modifier.padding(start = 10.dp).size(20.dp))
                }
            }
        }
        PillButton(stringResource(R.string.common_close), filled = false, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), onClick = onDismiss)
    }
}
