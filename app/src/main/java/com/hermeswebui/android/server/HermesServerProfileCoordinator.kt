package com.hermeswebui.android.server

import android.app.AlertDialog
import android.content.Context
import android.widget.Toast
import com.hermeswebui.android.R
import com.hermeswebui.android.core.security.UrlOrigins
import com.hermeswebui.android.data.DiagnosticsLogger
import com.hermeswebui.android.data.HermesApiClient
import com.hermeswebui.android.data.ServerProfile
import com.hermeswebui.android.data.ServerType
import com.hermeswebui.android.data.SettingsRepository
import com.hermeswebui.android.domain.ServerUrlValidator
import com.hermeswebui.android.ui.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class ServerValidationFlow {
    CONFIGURED_STARTUP,
    PERSISTENCE
}

internal fun shouldShowAuthRequiredToast(flow: ServerValidationFlow): Boolean =
    flow == ServerValidationFlow.PERSISTENCE

class HermesServerProfileCoordinator(
    private val context: Context,
    private val activityScope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val viewModel: MainViewModel,
    private val serverUrlValidator: ServerUrlValidator,
    private val onOpenInExternalBrowser: (String) -> Unit,
    private val onPrepareCurrentProfileChange: (String, String) -> Unit,
    private val onPerformServerProfileSwitch: (ServerProfile) -> Unit,
    private val onRefreshConfiguredHermes: (String) -> Unit,
    private val onApproveProxySignIn: (String, String) -> Unit
) {
    private var serverValidationJob: Job? = null
    private var proxySignInDialog: AlertDialog? = null

    fun dispose() {
        serverValidationJob?.cancel()
        proxySignInDialog?.dismiss()
        proxySignInDialog = null
    }

    fun preflightConfiguredStartupServer(
        serverUrl: String,
        startUrl: String,
        onContinueToWebView: (String) -> Unit
    ) {
        validateServerBeforePersist(
            serverUrl = serverUrl,
            openSettingsOnFailure = true,
            validationFlow = ServerValidationFlow.CONFIGURED_STARTUP,
            onFailure = null
        ) {
            onContinueToWebView(startUrl)
        }
    }

    fun validateServerForPersistence(
        serverUrl: String,
        openSettingsOnFailure: Boolean = false,
        onFailure: ((HermesApiClient.ServerReadinessResult) -> Unit)? = null,
        onSuccess: () -> Unit
    ) {
        validateServerBeforePersist(
            serverUrl = serverUrl,
            openSettingsOnFailure = openSettingsOnFailure,
            onFailure = onFailure,
            onSuccess = onSuccess
        )
    }

    fun handleAddServerProfile(name: String, url: String, serverType: ServerType = ServerType.UNSPECIFIED) {
        val trimmedName = name.trim()
        val trimmedUrl = url.trim()

        if (!serverUrlValidator.isValid(trimmedUrl)) {
            Toast.makeText(context, context.getString(R.string.server_url_invalid), Toast.LENGTH_LONG).show()
            return
        }

        val existingProfiles = settingsRepository.getProfiles()
        when (ServerProfileRules.findConflict(existingProfiles, trimmedName, trimmedUrl)) {
            ServerProfileConflict.URL -> {
                Toast.makeText(context, context.getString(R.string.server_url_exists), Toast.LENGTH_LONG).show()
                return
            }
            ServerProfileConflict.NAME -> {
                Toast.makeText(context, context.getString(R.string.server_name_exists), Toast.LENGTH_LONG).show()
                return
            }
            null -> Unit
        }

        validateServerBeforePersist(
            trimmedUrl,
            onFailure = { result ->
                showServerValidationRecoveryDialog(
                    trimmedUrl,
                    result,
                    context.getString(R.string.server_add),
                    onUseHttpsUrl = { httpsUrl -> handleAddServerProfile(trimmedName, httpsUrl, serverType) }
                ) {
                    val profile = viewModel.addServerProfile(
                        name = trimmedName.ifBlank { trimmedUrl },
                        url = trimmedUrl,
                        serverType = serverType
                    )
                    if (profile != null) {
                        Toast.makeText(context, context.getString(R.string.server_added_unchecked, profile.name), Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(context, context.getString(R.string.server_add_failed), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        ) {
            val profile = viewModel.addServerProfile(
                name = trimmedName.ifBlank { trimmedUrl },
                url = trimmedUrl,
                serverType = serverType
            )
            if (profile != null) {
                Toast.makeText(context, context.getString(R.string.server_added, profile.name), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, context.getString(R.string.server_add_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun handleEditServerProfile(profileId: String, newName: String, newUrl: String, serverType: ServerType? = null) {
        val trimmedName = newName.trim()
        val trimmedUrl = newUrl.trim()
        if (!serverUrlValidator.isValid(trimmedUrl)) {
            Toast.makeText(context, context.getString(R.string.server_url_invalid), Toast.LENGTH_LONG).show()
            return
        }
        when (
            ServerProfileRules.findConflict(
                existingProfiles = settingsRepository.getProfiles(),
                candidateName = trimmedName,
                candidateUrl = trimmedUrl,
                excludedProfileId = profileId
            )
        ) {
            ServerProfileConflict.URL -> {
                Toast.makeText(context, context.getString(R.string.server_url_exists), Toast.LENGTH_LONG).show()
                return
            }
            ServerProfileConflict.NAME -> {
                Toast.makeText(context, context.getString(R.string.server_name_exists), Toast.LENGTH_LONG).show()
                return
            }
            null -> Unit
        }
        if (settingsRepository.getProfiles().any { it.id == profileId && it.url == trimmedUrl }) {
            updateProfileAndFollowCurrent(profileId, trimmedName, trimmedUrl, serverType)
            Toast.makeText(context, context.getString(R.string.server_updated), Toast.LENGTH_SHORT).show()
            return
        }
        validateServerBeforePersist(
            trimmedUrl,
            onFailure = { result ->
                showServerValidationRecoveryDialog(
                    trimmedUrl,
                    result,
                    context.getString(R.string.server_save_changes),
                    onUseHttpsUrl = { httpsUrl -> handleEditServerProfile(profileId, trimmedName, httpsUrl, serverType) }
                ) {
                    updateProfileAndFollowCurrent(profileId, trimmedName, trimmedUrl, serverType)
                    Toast.makeText(context, context.getString(R.string.server_updated_unchecked), Toast.LENGTH_LONG).show()
                }
            }
        ) {
            updateProfileAndFollowCurrent(profileId, trimmedName, trimmedUrl, serverType)
            Toast.makeText(context, context.getString(R.string.server_updated), Toast.LENGTH_SHORT).show()
        }
    }

    /** Editing the Current profile's URL reloads the WebView on the new server. */
    private fun updateProfileAndFollowCurrent(profileId: String, name: String, url: String, serverType: ServerType?) {
        val previous = settingsRepository.getActiveProfile()?.takeIf { it.id == profileId }
        val action = SelectedServerNavigation.profileEditAction(previous, url)
        if (previous != null && action != ServerProfileEditAction.NONE) {
            onPrepareCurrentProfileChange(previous.url, url)
        }
        viewModel.updateServerProfile(profileId, name, url, serverType)
        if (previous != null) viewModel.refreshSettingsFromRepository()
        when (action) {
            ServerProfileEditAction.NONE -> Unit
            ServerProfileEditAction.REFRESH -> onRefreshConfiguredHermes(url)
            ServerProfileEditAction.SWITCH -> settingsRepository.getActiveProfile()?.let(onPerformServerProfileSwitch)
        }
    }

    fun handleDeleteServerProfile(profileId: String) {
        settingsRepository.getProfiles().firstOrNull { it.id == profileId }?.let { profile ->
            settingsRepository.clearSilencedAuthPromptForUrl(profile.url)
        }
        viewModel.deleteServerProfile(profileId)
        Toast.makeText(context, context.getString(R.string.server_deleted), Toast.LENGTH_SHORT).show()
    }

    fun handleSwitchServerProfile(profileId: String) {
        val newProfile = settingsRepository.getProfiles().firstOrNull { it.id == profileId } ?: return

        if (!serverUrlValidator.isValid(newProfile.url)) {
            DiagnosticsLogger.record(
                context,
                "server_switch_health_check_blocked",
                mapOf(
                    "origin" to DiagnosticsLogger.originOnly(newProfile.url),
                    "decision" to "invalid_url"
                )
            )
            Toast.makeText(context, context.getString(R.string.server_invalid_named, newProfile.url), Toast.LENGTH_LONG).show()
            return
        }

        serverValidationJob?.cancel()
        DiagnosticsLogger.record(
            context,
            "server_switch_health_check_start",
            mapOf(
                "origin" to DiagnosticsLogger.originOnly(newProfile.url),
                "profile_id" to newProfile.id
            )
        )
        viewModel.setServerValidationState(
            isChecking = true,
            message = context.getString(R.string.server_switch_checking, newProfile.name),
            isError = false
        )
        serverValidationJob = activityScope.launch {
            val result = HermesApiClient.checkServerReadiness(newProfile.url)
            if (result.signInRedirectOrigin != null) {
                showProxySignInConfirmation(newProfile.url, result.signInRedirectOrigin) {
                    performServerProfileSwitch(newProfile)
                }
                return@launch
            }
            val reachable = result.isReady || HermesApiClient.isServerReachable(newProfile.url)
            DiagnosticsLogger.record(
                context,
                "server_switch_health_check_result",
                mapOf(
                    "origin" to DiagnosticsLogger.originOnly(newProfile.url),
                    "profile_id" to newProfile.id,
                    "status" to result.status.name,
                    "ready" to result.isReady.toString(),
                    "reachable" to reachable.toString()
                )
            )

            val action = SelectedServerNavigation.switchAction(
                isReady = result.isReady,
                reachable = reachable,
                status = result.status,
                authPromptSilenced = settingsRepository.isAuthPromptSilencedForUrl(newProfile.url)
            )
            if (action == ServerSwitchAction.CONFIRM_SWITCH) {
                val message = context.getString(R.string.server_switch_ready, newProfile.name)
                viewModel.setServerValidationState(
                    isChecking = false,
                    message = message,
                    isError = false
                )
                showServerSwitchConfirmation(newProfile, context.getString(R.string.server_reachable_title), message)
                return@launch
            }

            if (action != ServerSwitchAction.BLOCK) {
                if (action == ServerSwitchAction.SWITCH_NOW) {
                    DiagnosticsLogger.record(
                        context,
                        "server_switch_auth_required_auto_proceed_silenced",
                        mapOf(
                            "origin" to DiagnosticsLogger.originOnly(newProfile.url),
                            "profile_id" to newProfile.id
                        )
                    )
                    viewModel.clearServerValidationState()
                    performServerProfileSwitch(newProfile)
                    return@launch
                }
                val message = context.getString(R.string.server_switch_sign_in, newProfile.name)
                viewModel.setServerValidationState(
                    isChecking = false,
                    message = message,
                    isError = false
                )
                showAuthRequiredSwitchConfirmation(newProfile, message)
                return@launch
            }

            val blockedMessage = "${newProfile.name}: ${ServerMessages.of(context, result)}"
            viewModel.setServerValidationState(
                isChecking = false,
                message = blockedMessage,
                isError = true
            )
            DiagnosticsLogger.record(
                context,
                "server_switch_health_check_blocked",
                mapOf(
                    "origin" to DiagnosticsLogger.originOnly(newProfile.url),
                    "profile_id" to newProfile.id,
                    "status" to result.status.name,
                    "decision" to "stay_current_server"
                )
            )
            showServerHealthBlockedDialog(newProfile, result)
        }
    }

    private fun showServerSwitchConfirmation(profile: ServerProfile, title: String, message: String) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton(context.getString(R.string.common_cancel)) { dialog, _ ->
                DiagnosticsLogger.record(
                    context,
                    "server_switch_cancelled",
                    mapOf("origin" to DiagnosticsLogger.originOnly(profile.url), "profile_id" to profile.id)
                )
                dialog.dismiss()
            }
            .setPositiveButton(context.getString(R.string.server_switch)) { _, _ ->
                performServerProfileSwitch(profile)
            }
            .show()
    }

    private fun showAuthRequiredSwitchConfirmation(profile: ServerProfile, message: String) {
        val padding = (16 * context.resources.displayMetrics.density).toInt()
        val checkBox = android.widget.CheckBox(context).apply {
            text = context.getString(R.string.server_switch_do_not_ask_again)
        }
        val messageView = android.widget.TextView(context).apply {
            text = message
            setPadding(0, 0, 0, padding)
        }
        val container = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(padding, padding, padding, 0)
            addView(messageView)
            addView(checkBox)
        }

        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.server_sign_in_required))
            .setView(container)
            .setNegativeButton(context.getString(R.string.common_cancel)) { dialog, _ ->
                DiagnosticsLogger.record(
                    context,
                    "server_switch_cancelled",
                    mapOf("origin" to DiagnosticsLogger.originOnly(profile.url), "profile_id" to profile.id)
                )
                dialog.dismiss()
            }
            .setPositiveButton(context.getString(R.string.server_switch)) { _, _ ->
                if (checkBox.isChecked) {
                    settingsRepository.silenceAuthPromptForUrl(profile.url)
                    DiagnosticsLogger.record(
                        context,
                        "server_switch_auth_prompt_silenced",
                        mapOf(
                            "origin" to DiagnosticsLogger.originOnly(profile.url),
                            "profile_id" to profile.id
                        )
                    )
                }
                performServerProfileSwitch(profile)
            }
            .show()
    }

    private fun showServerHealthBlockedDialog(
        profile: ServerProfile,
        result: HermesApiClient.ServerReadinessResult
    ) {
        showServerValidationRecoveryDialog(
            url = profile.url,
            result = result,
            positiveLabel = context.getString(R.string.server_switch_anyway)
        ) { performServerProfileSwitch(profile) }
    }

    private fun showServerValidationRecoveryDialog(
        url: String,
        result: HermesApiClient.ServerReadinessResult,
        positiveLabel: String,
        onUseHttpsUrl: ((String) -> Unit)? = null,
        onProceedAnyway: () -> Unit
    ) {
        val body = buildString {
            appendLine(ServerMessages.of(context, result))
            result.diagnostics?.takeIf { it.isNotBlank() }?.let {
                appendLine()
                appendLine(context.getString(R.string.server_diagnostics))
                append(it)
            }
        }.trim()
        DiagnosticsLogger.record(
            context,
            "server_validation_recovery_dialog_shown",
            mapOf(
                "origin" to DiagnosticsLogger.originOnly(url),
                "status" to result.status.name
            )
        )
        val httpsUpgradeUrl = result.httpsUpgradeUrl
        val builder = AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.server_check_failed))
            .setMessage(body)
        if (httpsUpgradeUrl != null && onUseHttpsUrl != null) {
            // Re-runs the same add/edit validation with the upgraded URL before anything is saved.
            builder.setNeutralButton(context.getString(R.string.server_use_https)) { _, _ ->
                DiagnosticsLogger.record(
                    context,
                    "server_validation_use_https",
                    mapOf("origin" to DiagnosticsLogger.originOnly(httpsUpgradeUrl))
                )
                onUseHttpsUrl(httpsUpgradeUrl)
            }
        } else {
            builder.setNeutralButton(context.getString(R.string.server_open_browser)) { _, _ ->
                DiagnosticsLogger.record(
                    context,
                    "server_validation_open_browser",
                    mapOf(
                        "origin" to DiagnosticsLogger.originOnly(url),
                        "status" to result.status.name
                    )
                )
                onOpenInExternalBrowser(url)
            }
        }
        builder
            .setNegativeButton(context.getString(R.string.common_cancel), null)
            .setPositiveButton(positiveLabel) { _, _ ->
                DiagnosticsLogger.record(
                    context,
                    "server_validation_proceed_anyway",
                    mapOf(
                        "origin" to DiagnosticsLogger.originOnly(url),
                        "status" to result.status.name
                    )
                )
                onProceedAnyway()
            }
            .show()
    }

    private fun performServerProfileSwitch(profile: ServerProfile) {
        DiagnosticsLogger.record(
            context,
            "server_switch_confirmed",
            mapOf("origin" to DiagnosticsLogger.originOnly(profile.url), "profile_id" to profile.id)
        )
        onPerformServerProfileSwitch(profile)
    }

    private fun showProxySignInConfirmation(serverUrl: String, loginOrigin: String, onContinue: () -> Unit) {
        val validationJob = serverValidationJob
        proxySignInDialog?.dismiss()
        viewModel.setServerValidationState(
            isChecking = false,
            message = context.getString(R.string.server_sign_in_verify),
            isError = false
        )
        proxySignInDialog = AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.server_sign_in_continue_title))
            .setMessage(
                context.getString(R.string.server_sign_in_redirected_check, UrlOrigins.pageOrigin(serverUrl).orEmpty(), loginOrigin)
            )
            .setNegativeButton(context.getString(R.string.common_cancel), null)
            .setPositiveButton(context.getString(R.string.common_continue)) { _, _ ->
                if (serverValidationJob === validationJob) {
                    onApproveProxySignIn(serverUrl, loginOrigin)
                    viewModel.clearServerValidationState()
                    onContinue()
                }
            }
            .show()
    }

    private fun validateServerBeforePersist(
        serverUrl: String,
        openSettingsOnFailure: Boolean = false,
        validationFlow: ServerValidationFlow = ServerValidationFlow.PERSISTENCE,
        onFailure: ((HermesApiClient.ServerReadinessResult) -> Unit)? = null,
        onSuccess: () -> Unit
    ) {
        serverValidationJob?.cancel()
        DiagnosticsLogger.record(
            context,
            "server_validation_start",
            mapOf("origin" to DiagnosticsLogger.originOnly(serverUrl))
        )
        viewModel.setServerValidationState(
            isChecking = true,
            message = context.getString(R.string.server_checking),
            isError = false
        )
        serverValidationJob = activityScope.launch {
            val result = HermesApiClient.checkServerReadiness(serverUrl)
            DiagnosticsLogger.record(
                context,
                "server_validation_result",
                mapOf(
                    "origin" to DiagnosticsLogger.originOnly(serverUrl),
                    "status" to result.status.name,
                    "ready" to result.isReady.toString()
                )
            )

            if (result.signInRedirectOrigin != null) {
                showProxySignInConfirmation(serverUrl, result.signInRedirectOrigin, onSuccess)
                return@launch
            }
            val authRequiredButReachable = !result.isReady &&
                result.status == HermesApiClient.ServerReadinessStatus.AUTH_REQUIRED &&
                HermesApiClient.isServerReachable(serverUrl)
            if (authRequiredButReachable) {
                DiagnosticsLogger.record(
                    context,
                    "server_validation_soft_pass_auth_required",
                    mapOf("origin" to DiagnosticsLogger.originOnly(serverUrl))
                )
                viewModel.clearServerValidationState()
                if (shouldShowAuthRequiredToast(validationFlow)) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.server_sign_in_finish),
                        Toast.LENGTH_LONG
                    ).show()
                }
                onSuccess()
                return@launch
            }

            if (!result.isReady) {
                viewModel.setServerValidationState(
                    isChecking = false,
                    message = ServerMessages.of(context, result),
                    isError = true,
                    details = result.diagnostics
                )
                val handled = onFailure != null
                if (handled) {
                    onFailure.invoke(result)
                } else {
                    if (openSettingsOnFailure) {
                        viewModel.openSettingsWithServerValidation(ServerMessages.of(context, result), details = result.diagnostics)
                    }
                    Toast.makeText(context, ServerMessages.of(context, result), Toast.LENGTH_LONG).show()
                }
                return@launch
            }
            viewModel.clearServerValidationState()
            onSuccess()
        }
    }

}
