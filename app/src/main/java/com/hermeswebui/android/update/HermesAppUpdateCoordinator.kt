package com.hermeswebui.android.update

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.webkit.URLUtil
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.hermeswebui.android.MainActivity
import com.hermeswebui.android.R
import com.hermeswebui.android.data.SettingsRepository
import com.hermeswebui.android.ui.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class HermesAppUpdateCoordinator(
    private val context: Context,
    private val activityScope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val viewModel: MainViewModel,
    private val playUpdateClient: PlayUpdateClient,
    private val updateChannel: String,
    private val githubReleasesApiUrl: String,
    private val githubReleasesPageUrl: String,
    private val notificationChannelId: String,
    private val notificationPermissionState: () -> String,
    private val requestNotificationPermissionIfNeeded: () -> Unit,
    private val isActivityVisible: () -> Boolean,
    private val appVersionName: () -> String
) {
    companion object {
        const val ACTION_START_PLAY_UPDATE = "com.hermeswebui.android.START_PLAY_UPDATE"
        const val ACTION_DOWNLOAD_APP_UPDATE = "com.hermeswebui.android.DOWNLOAD_APP_UPDATE"
        const val ACTION_INSTALL_DOWNLOADED_APP_UPDATE = "com.hermeswebui.android.INSTALL_DOWNLOADED_APP_UPDATE"
        const val EXTRA_APP_UPDATE_DOWNLOAD_URL = "com.hermeswebui.android.extra.APP_UPDATE_DOWNLOAD_URL"
        const val EXTRA_APP_UPDATE_FILE_NAME = "com.hermeswebui.android.extra.APP_UPDATE_FILE_NAME"
        const val EXTRA_APP_UPDATE_DOWNLOAD_ID = "com.hermeswebui.android.extra.APP_UPDATE_DOWNLOAD_ID"

        private const val APP_UPDATE_NOTIFICATION_ID = AppUpdateNotice.NOTIFICATION_ID
        private const val APP_UPDATE_INSTALL_READY_NOTIFICATION_ID = 7_002
        private const val GITHUB_DOWNLOAD_MONITOR_INTERVAL_MS = 5_000L

        /** Whether an update's own notification started the app. */
        fun isUpdateAction(action: String?): Boolean =
            action == ACTION_START_PLAY_UPDATE || action == ACTION_DOWNLOAD_APP_UPDATE || action == ACTION_INSTALL_DOWNLOADED_APP_UPDATE
    }

    private var automaticAppUpdateCheckJob: Job? = null
    private var githubDownloadMonitorJob: Job? = null

    fun appUpdateChannelLabel(): String {
        return when (updateChannel) {
            "github" -> "GitHub Releases"
            "play" -> "Google Play"
            else -> context.getString(R.string.update_channel_none)
        }
    }

    fun scheduleAutomaticAppUpdateCheck() {
        val settings = viewModel.uiState.value.settings
        if (!settings.isConfigured) return
        if (!settingsRepository.isAppUpdateAlertsEnabled()) return
        if (!settingsRepository.isAutomaticAppUpdateChecksEnabled()) return
        if (automaticAppUpdateCheckJob?.isActive == true) return

        automaticAppUpdateCheckJob = activityScope.launch {
            try {
                checkForAppUpdates(force = false)
            } finally {
                automaticAppUpdateCheckJob = null
            }
        }
    }

    fun cancelAutomaticAppUpdateCheck() {
        automaticAppUpdateCheckJob?.cancel()
        automaticAppUpdateCheckJob = null
    }

    fun startPendingGitHubDownloadMonitor() {
        if (githubDownloadMonitorJob?.isActive == true) return
        githubDownloadMonitorJob = activityScope.launch {
            while (isActive) {
                if (!isActivityVisible()) {
                    githubDownloadMonitorJob = null
                    return@launch
                }
                if (!checkPendingGitHubDownloadForInstall()) {
                    githubDownloadMonitorJob = null
                    return@launch
                }
                delay(GITHUB_DOWNLOAD_MONITOR_INTERVAL_MS)
            }
        }
    }

    fun stopPendingGitHubDownloadMonitor() {
        githubDownloadMonitorJob?.cancel()
        githubDownloadMonitorJob = null
    }

    fun checkForAppUpdates(force: Boolean) {
        if (!settingsRepository.shouldCheckForAppUpdates(force)) return
        viewModel.setAppUpdateStatus(if (force) context.getString(R.string.update_status_checking) else null)

        when (updateChannel) {
            "github" -> checkGitHubAppUpdate(force)
            "play" -> checkPlayAppUpdate(force)
            else -> {
                if (force) {
                    viewModel.setAppUpdateStatus(context.getString(R.string.update_no_provider))
                    Toast.makeText(context, context.getString(R.string.update_no_provider), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun handleIntent(intent: Intent?): Boolean {
        return when (intent?.action) {
            ACTION_START_PLAY_UPDATE -> {
                startPlayUpdateFlow()
                true
            }

            ACTION_DOWNLOAD_APP_UPDATE -> {
                val downloadUrl = intent.getStringExtra(EXTRA_APP_UPDATE_DOWNLOAD_URL)
                val fileName = intent.getStringExtra(EXTRA_APP_UPDATE_FILE_NAME)
                downloadGitHubUpdate(downloadUrl, fileName)
                true
            }

            ACTION_INSTALL_DOWNLOADED_APP_UPDATE -> {
                val downloadId = intent.getLongExtra(EXTRA_APP_UPDATE_DOWNLOAD_ID, -1L)
                NotificationManagerCompat.from(context).cancel(APP_UPDATE_INSTALL_READY_NOTIFICATION_ID)
                viewModel.setAppUpdateInstallReady(false)
                // Only what this app fetched itself, whatever number it is asked for.
                promptInstallDownloadedGithubUpdate(downloadId.takeIf { it > 0L && it == settingsRepository.pendingGitHubUpdateDownloadId() } ?: -1L)
                true
            }

            else -> false
        }
    }

    fun downloadAvailableGitHubUpdate() {
        val pendingDownloadId = settingsRepository.pendingGitHubUpdateDownloadId()
        if (pendingDownloadId > 0L) {
            promptInstallDownloadedGithubUpdate(pendingDownloadId)
            return
        }
        viewModel.setAppUpdateInstallReady(false)
        val state = viewModel.uiState.value
        downloadGitHubUpdate(state.appUpdateDownloadUrl, state.appUpdateFileName)
    }

    fun resumePlayUpdateIfNeeded() {
        if (updateChannel != "play") return
        playUpdateClient.resumeUpdateInProgress()
    }

    /** What Android knows of a download; null when its download service does not answer. */
    private fun lookUp(manager: DownloadManager, id: Long): android.database.Cursor? = runCatching { manager.query(DownloadManager.Query().setFilterById(id)) }.getOrNull()

    fun onDownloadComplete(downloadId: Long) {
        if (downloadId <= 0L) return
        val pendingId = settingsRepository.pendingGitHubUpdateDownloadId()
        if (pendingId <= 0L || pendingId != downloadId) return
        val manager = context.getSystemService(DownloadManager::class.java)
        val cursor = lookUp(manager, downloadId) ?: return
        cursor.use {
            if (!it.moveToFirst()) {
                settingsRepository.clearPendingGitHubUpdateDownload()
                viewModel.setAppUpdateInstallReady(false)
                return
            }
            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            if (status != DownloadManager.STATUS_SUCCESSFUL) {
                if (status == DownloadManager.STATUS_FAILED) {
                    settingsRepository.clearPendingGitHubUpdateDownload()
                    viewModel.setAppUpdateInstallReady(false)
                    Toast.makeText(context, context.getString(R.string.update_download_failed), Toast.LENGTH_LONG).show()
                }
                return
            }
        }
        if (isActivityVisible()) {
            viewModel.setAppUpdateInstallReady(true)
            Toast.makeText(context, context.getString(R.string.update_downloaded_hint), Toast.LENGTH_LONG).show()
        } else {
            viewModel.setAppUpdateInstallReady(true)
            showInstallReadyNotification(downloadId)
        }
    }

    fun resumePendingGitHubInstallIfReady() {
        if (checkPendingGitHubDownloadForInstall()) {
            startPendingGitHubDownloadMonitor()
        } else {
            stopPendingGitHubDownloadMonitor()
        }
    }

    private fun checkPendingGitHubDownloadForInstall(): Boolean {
        val pendingId = settingsRepository.pendingGitHubUpdateDownloadId()
        if (pendingId <= 0L) {
            viewModel.setAppUpdateInstallReady(false)
            return false
        }
        val manager = context.getSystemService(DownloadManager::class.java)
        val cursor = lookUp(manager, pendingId) ?: return false
        cursor.use {
            if (!it.moveToFirst()) {
                settingsRepository.clearPendingGitHubUpdateDownload()
                viewModel.setAppUpdateInstallReady(false)
                return false
            }
            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    if (manager.getUriForDownloadedFile(pendingId) == null) {
                        settingsRepository.clearPendingGitHubUpdateDownload()
                        viewModel.setAppUpdateInstallReady(false)
                        return false
                    }
                    if (!canRequestUnknownAppInstalls()) {
                        viewModel.setAppUpdateInstallReady(true)
                        return false
                    }
                    viewModel.setAppUpdateInstallReady(true)
                    return false
                }
                DownloadManager.STATUS_FAILED -> {
                    settingsRepository.clearPendingGitHubUpdateDownload()
                    viewModel.setAppUpdateInstallReady(false)
                    return false
                }
                DownloadManager.STATUS_PENDING,
                DownloadManager.STATUS_RUNNING,
                DownloadManager.STATUS_PAUSED -> {
                    viewModel.setAppUpdateInstallReady(false)
                    return true
                }
                else -> {
                    viewModel.setAppUpdateInstallReady(false)
                    return false
                }
            }
        }
        return false
    }

    fun cleanupInstalledGitHubUpdateArtifact() {
        val downloadId = settingsRepository.pendingGitHubUpdateCleanupDownloadId()
        if (downloadId <= 0L) return
        runCatching {
            context.getSystemService(DownloadManager::class.java).remove(downloadId)
        }
        settingsRepository.clearPendingGitHubUpdateCleanupDownload()
    }

    private fun checkGitHubAppUpdate(force: Boolean) {
        activityScope.launch {
            val result = GitHubReleaseUpdateChecker(
                apiUrl = githubReleasesApiUrl,
                fallbackReleaseUrl = githubReleasesPageUrl
            ).check(appVersionName())

            when (result) {
                is AppUpdateCheckResult.Available -> {
                    viewModel.setAvailableAppUpdate(result)
                    viewModel.setAppUpdateStatus(context.getString(R.string.update_status_available, result.version))
                    maybeShowGitHubAppUpdateNotification(result, force)
                }

                is AppUpdateCheckResult.Current -> {
                    viewModel.setCurrentAppRelease(result)
                    viewModel.setAppUpdateStatus(context.getString(R.string.update_status_current, appVersionName().removeSuffix("-github")))
                    if (force) {
                        Toast.makeText(context, context.getString(R.string.update_none), Toast.LENGTH_SHORT).show()
                    }
                }

                is AppUpdateCheckResult.Failed -> {
                    if (force) {
                        val message = context.getString(R.string.update_check_failed)
                        viewModel.clearAvailableAppUpdate(message)
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                }

                AppUpdateCheckResult.Unsupported -> {
                    if (force) {
                        viewModel.clearAvailableAppUpdate("GitHub updates are not configured for this build.")
                    }
                }
            }
        }
    }

    private fun checkPlayAppUpdate(force: Boolean) {
        playUpdateClient.checkForUpdate(
            onAvailable = { version ->
                viewModel.setPlayUpdateAvailable(version)
                maybeShowPlayUpdateNotification(version, force)
            },
            onUpToDate = {
                if (force) {
                    viewModel.clearAvailableAppUpdate("You're on the latest Google Play build.")
                    Toast.makeText(context, "No Google Play update found", Toast.LENGTH_SHORT).show()
                }
            },
            onError = { errorMessage ->
                if (force) {
                    val message = errorMessage ?: "Could not check Google Play for updates."
                    viewModel.setAppUpdateStatus(message)
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    private fun maybeShowGitHubAppUpdateNotification(
        update: AppUpdateCheckResult.Available,
        force: Boolean
    ) {
        if (!settingsRepository.isAppUpdateAlertsEnabled() || !settingsRepository.shouldNotifyAppUpdate(update.version, force)) return
        if (AppUpdateNotice.post(context, update)) settingsRepository.markAppUpdateNotified(update.version)
        else if (force) requestNotificationPermissionIfNeeded()
    }

    private fun maybeShowPlayUpdateNotification(version: String, force: Boolean) {
        if (!settingsRepository.shouldNotifyAppUpdate("play-$version", force)) return
        val pendingIntent = PendingIntent.getActivity(
            context,
            version.hashCode(),
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_START_PLAY_UPDATE
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        showAppUpdateNotification(
            title = "Hermes Next update available",
            body = "A newer Google Play build is ready to install.",
            version = "play-$version",
            pendingIntent = pendingIntent,
            secondaryActionLabel = null,
            secondaryActionIntent = null,
            force = force
        )
    }

    private fun downloadGitHubUpdate(downloadUrl: String?, fileName: String?) {
        val url = downloadUrl?.trim().orEmpty()
        // The screen this comes by can be opened by any app, so the address is checked and not believed.
        if (updateChannel != "github" || !AppUpdateDownloadPolicy.isOwnRelease(url, githubReleasesPageUrl)) {
            Toast.makeText(context, context.getString(R.string.update_nothing_to_download), Toast.LENGTH_LONG).show()
            return
        }
        viewModel.setAppUpdateInstallReady(false)
        promptUnknownAppInstallPermissionForUpcomingUpdateInstall()
        val parsed = url.toUri()

        val safeFileName = AppUpdateDownloadPolicy.safeFileName(fileName)
            ?: URLUtil.guessFileName(url, null, "application/vnd.android.package-archive")
        val downloadId = runCatching { context.getSystemService(DownloadManager::class.java).enqueue(DownloadManager.Request(parsed).apply {
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setTitle(safeFileName)
            setDescription(context.getString(R.string.update_download_started))
            setAllowedOverMetered(true)
            setMimeType("application/vnd.android.package-archive")
            setDestinationInExternalFilesDir(
                context,
                Environment.DIRECTORY_DOWNLOADS,
                safeFileName
            )
        }) }.getOrNull()
        if (downloadId == null) {
            // Android's download service can be switched off, or the storage be gone.
            Toast.makeText(context, context.getString(R.string.update_download_failed), Toast.LENGTH_LONG).show()
            return
        }
        settingsRepository.markPendingGitHubUpdateDownload(downloadId)
        startPendingGitHubDownloadMonitor()
        Toast.makeText(context, context.getString(R.string.update_download_started), Toast.LENGTH_SHORT).show()
    }

    private fun promptUnknownAppInstallPermissionForUpcomingUpdateInstall() {
        if (canRequestUnknownAppInstalls()) return
        val settingsIntent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            "package:${context.packageName}".toUri()
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(settingsIntent) }
        Toast.makeText(
            context,
            context.getString(R.string.update_allow_installs),
            Toast.LENGTH_LONG
        ).show()
    }

    private fun promptInstallDownloadedGithubUpdate(downloadId: Long) {
        if (downloadId <= 0L) {
            viewModel.setAppUpdateInstallReady(false)
            Toast.makeText(context, context.getString(R.string.update_nothing_to_download), Toast.LENGTH_SHORT).show()
            return
        }
        val manager = context.getSystemService(DownloadManager::class.java)
        val cursor = lookUp(manager, downloadId) ?: return
        cursor.use {
            if (!it.moveToFirst()) {
                settingsRepository.clearPendingGitHubUpdateDownload()
                viewModel.setAppUpdateInstallReady(false)
                Toast.makeText(context, context.getString(R.string.update_file_gone), Toast.LENGTH_SHORT).show()
                return
            }

            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    viewModel.setAppUpdateInstallReady(true)
                    val apkUri = manager.getUriForDownloadedFile(downloadId)
                    if (apkUri == null) {
                        settingsRepository.clearPendingGitHubUpdateDownload()
                        viewModel.setAppUpdateInstallReady(false)
                        Toast.makeText(context, context.getString(R.string.update_file_gone), Toast.LENGTH_LONG).show()
                        return
                    }
                    launchPackageInstaller(downloadId, apkUri)
                }

                DownloadManager.STATUS_PENDING,
                DownloadManager.STATUS_RUNNING,
                DownloadManager.STATUS_PAUSED -> {
                    viewModel.setAppUpdateInstallReady(false)
                    Toast.makeText(context, context.getString(R.string.update_still_downloading), Toast.LENGTH_SHORT).show()
                }

                else -> {
                    settingsRepository.clearPendingGitHubUpdateDownload()
                    viewModel.setAppUpdateInstallReady(false)
                    Toast.makeText(context, context.getString(R.string.update_download_failed), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun launchPackageInstaller(downloadId: Long, apkUri: Uri) {
        val canRequestInstalls = canRequestUnknownAppInstalls()
        if (!canRequestInstalls) {
            viewModel.setAppUpdateInstallReady(true)
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri()
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settingsIntent) }
            Toast.makeText(
                context,
                context.getString(R.string.update_allow_installs),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val started = runCatching { context.startActivity(installIntent) }.isSuccess
        if (started) {
            NotificationManagerCompat.from(context).cancel(APP_UPDATE_INSTALL_READY_NOTIFICATION_ID)
            settingsRepository.markPendingGitHubUpdateCleanupDownload(downloadId)
            settingsRepository.clearPendingGitHubUpdateDownload()
            viewModel.setAppUpdateInstallReady(false)
        } else {
            viewModel.setAppUpdateInstallReady(true)
            Toast.makeText(context, context.getString(R.string.update_no_installer), Toast.LENGTH_LONG).show()
        }
    }

    private fun canRequestUnknownAppInstalls(): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    @SuppressLint("MissingPermission")
    private fun showInstallReadyNotification(downloadId: Long) {
        if (notificationPermissionState() != "granted") return
        viewModel.setAppUpdateInstallReady(true)
        val installIntent = PendingIntent.getActivity(
            context,
            downloadId.hashCode(),
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_INSTALL_DOWNLOADED_APP_UPDATE
                putExtra(EXTRA_APP_UPDATE_DOWNLOAD_ID, downloadId)
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, notificationChannelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.update_downloaded_title))
            .setContentText(context.getString(R.string.update_downloaded_text))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setColor(ContextCompat.getColor(context, R.color.brand_sky))
            .setContentIntent(installIntent)
            .addAction(0, context.getString(R.string.update_install), installIntent)
            .build()
        NotificationManagerCompat.from(context).notify(APP_UPDATE_INSTALL_READY_NOTIFICATION_ID, notification)
    }

    @SuppressLint("MissingPermission")
    private fun showAppUpdateNotification(
        title: String,
        body: String,
        version: String,
        pendingIntent: PendingIntent,
        secondaryActionLabel: String?,
        secondaryActionIntent: PendingIntent?,
        force: Boolean
    ) {
        if (!settingsRepository.isAppUpdateAlertsEnabled()) return
        if (notificationPermissionState() != "granted") {
            if (force) {
                requestNotificationPermissionIfNeeded()
                Toast.makeText(context, body, Toast.LENGTH_LONG).show()
            }
            return
        }

        val notification = NotificationCompat.Builder(context, notificationChannelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setColor(ContextCompat.getColor(context, R.color.brand_sky))
            .setContentIntent(pendingIntent)
            .apply {
                if (!secondaryActionLabel.isNullOrBlank() && secondaryActionIntent != null) {
                    addAction(0, secondaryActionLabel, secondaryActionIntent)
                }
            }
            .build()

        NotificationManagerCompat.from(context).notify(APP_UPDATE_NOTIFICATION_ID, notification)
        settingsRepository.markAppUpdateNotified(version)
    }

    fun startPlayUpdateFlow() {
        playUpdateClient.startUpdate(
            onUnavailable = {
                Toast.makeText(context, "No Google Play update is available right now", Toast.LENGTH_SHORT).show()
            },
            onError = {
                Toast.makeText(context, "Could not start Google Play update", Toast.LENGTH_LONG).show()
            }
        )
    }
}
