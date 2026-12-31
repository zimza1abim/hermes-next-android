package com.hermeswebui.android.update

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.hermeswebui.android.BuildConfig
import com.hermeswebui.android.HermesNotificationChannelId
import com.hermeswebui.android.MainActivity
import com.hermeswebui.android.R
import com.hermeswebui.android.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tells of a new version. Settings looks for one itself ([HermesAppUpdateCoordinator]); the chats, which are what
 * people open, look through [look]. A tap goes on in Settings, where the update is downloaded and installed.
 */
internal object AppUpdateNotice {
    const val NOTIFICATION_ID = 7_001
    private const val AGAIN_AFTER_MS = 6 * 60 * 60 * 1_000L
    @Volatile private var lookedAt: Long? = null

    /** The chats come up many times a day: one look every few hours is enough. */
    fun isDue(lookedAt: Long?, now: Long): Boolean = lookedAt == null || now - lookedAt >= AGAIN_AFTER_MS

    /** Takes away the file of an update that was handed to Android's installer, whichever screen the app opens on. */
    fun clearInstalled(context: Context, settings: SettingsRepository) {
        val downloadId = settings.pendingGitHubUpdateCleanupDownloadId()
        if (downloadId <= 0L) return
        runCatching { context.getSystemService(DownloadManager::class.java).remove(downloadId) }
        settings.clearPendingGitHubUpdateCleanupDownload()
    }

    /** Looks for a new version when it is time to, and says so once per version. */
    suspend fun look(context: Context) {
        if (BuildConfig.UPDATE_CHANNEL != "github") return
        val now = SystemClock.elapsedRealtime()
        if (!isDue(lookedAt, now)) return
        val settings = withContext(Dispatchers.IO) { SettingsRepository(context.applicationContext).also { clearInstalled(context, it) } }
        if (!settings.shouldCheckForAppUpdates()) return
        lookedAt = now
        when (val found = GitHubReleaseUpdateChecker(BuildConfig.GITHUB_RELEASES_API_URL, BuildConfig.GITHUB_RELEASES_PAGE_URL).check(BuildConfig.VERSION_NAME)) {
            is AppUpdateCheckResult.Available -> if (settings.shouldNotifyAppUpdate(found.version) && post(context, found)) settings.markAppUpdateNotified(found.version)
            // No network just now: the next time the chats open looks again.
            is AppUpdateCheckResult.Failed -> lookedAt = null
            else -> Unit
        }
    }

    /** False when Android shows no notifications of this app. */
    @SuppressLint("MissingPermission")
    fun post(context: Context, update: AppUpdateCheckResult.Available): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val notes = PendingIntent.getActivity(context, update.releaseUrl.hashCode(), Intent(Intent.ACTION_VIEW, update.releaseUrl.toUri()), flags)
        val download = update.downloadUrl?.let { url ->
            PendingIntent.getActivity(
                context, url.hashCode(),
                Intent(context, MainActivity::class.java)
                    .setAction(HermesAppUpdateCoordinator.ACTION_DOWNLOAD_APP_UPDATE)
                    .putExtra(HermesAppUpdateCoordinator.EXTRA_APP_UPDATE_DOWNLOAD_URL, url)
                    .putExtra(HermesAppUpdateCoordinator.EXTRA_APP_UPDATE_FILE_NAME, update.fileName ?: "hermes-next-v${update.version}-github.apk")
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                flags,
            )
        }
        val hint = context.getString(if (download != null) R.string.update_notice_download else R.string.update_notice_read)
        val text = listOfNotNull(hint, update.releaseNotes).joinToString("\n\n")
        val notification = NotificationCompat.Builder(context, HermesNotificationChannelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.update_notice_title, update.version))
            .setContentText(hint)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setColor(ContextCompat.getColor(context, R.color.brand_sky))
            .setContentIntent(download ?: notes)
            .apply { if (download != null) addAction(0, context.getString(R.string.update_whats_new), notes) }
            .build()
        return runCatching { manager.notify(NOTIFICATION_ID, notification) }.isSuccess
    }
}
