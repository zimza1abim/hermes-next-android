package com.hermeswebui.android.assistant.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.hermeswebui.android.R

/**
 * Keeps a call alive with the screen off.
 *
 * The type is `microphone`, which is what Android requires for a recording that outlives the activity,
 * and the notification is a call notification: the elapsed time, mute and hang up, on the lock screen.
 */
class VoiceService : Service() {

    private var botName: String = ""
    private var startedAt: Long = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                botName = intent.getStringExtra(EXTRA_BOT).orEmpty()
                startedAt = System.currentTimeMillis()
                startForegroundCompat()
                starting = false
                // The call was over before this ran; now that Android has seen the notification, it may go.
                if (stopAfterStart) {
                    stopAfterStart = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            ACTION_HANG_UP -> {
                LiveController.running()?.hangUp()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            // The change comes back as [ACTION_REFRESH], the same way as one made on the call screen.
            ACTION_MUTE -> LiveController.running()?.toggleMute()
            ACTION_REFRESH -> if (LiveController.running() != null) startForegroundCompat()
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            else -> startForegroundCompat()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val notification = build()
        val started = startForegroundSafely {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(ID, notification)
            }
        }
        if (!started) stopSelf()
    }

    private fun build(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, VoiceActivity.resumeIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Delivered to this service, not to the activity: with the screen off there is no activity to
        // receive them, and the plan's floor is that a call can be ended from the notification.
        val hangUp = PendingIntent.getService(
            this, 1, Intent(this, VoiceService::class.java).setAction(ACTION_HANG_UP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val mute = PendingIntent.getService(
            this, 2, Intent(this, VoiceService::class.java).setAction(ACTION_MUTE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.voice_service_title, botName.ifBlank { "Hermes" }))
            .setContentText(getString(R.string.voice_service_body))
            .setWhen(startedAt)
            .setUsesChronometer(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .addAction(0, getString(if (LiveController.running()?.state?.value?.muted == true) R.string.voice_pill_unmute else R.string.voice_pill_mute), mute)
            .addAction(0, getString(R.string.voice_service_hang_up), hangUp)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.voice_service_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.voice_service_channel_desc)
                setShowBadge(false)
            })
        }
    }

    companion object {
        const val CHANNEL = "hermes_voice_call"
        const val ID = 4411
        const val ACTION_START = "com.hermeswebui.android.voice.START"
        const val ACTION_STOP = "com.hermeswebui.android.voice.STOP"
        const val ACTION_HANG_UP = "com.hermeswebui.android.voice.HANG_UP"
        const val ACTION_MUTE = "com.hermeswebui.android.voice.MUTE"
        const val ACTION_REFRESH = "com.hermeswebui.android.voice.REFRESH"
        private const val EXTRA_BOT = "bot"
        private const val TAG = "VoiceService"

        internal fun startForegroundSafely(block: () -> Unit): Boolean = try {
            block()
            true
        } catch (error: IllegalStateException) {
            runCatching { Log.w(TAG, "Voice service could not enter the foreground", error) }
            false
        } catch (error: SecurityException) {
            runCatching { Log.w(TAG, "Voice service foreground start refused", error) }
            false
        }

        fun start(context: Context, botName: String?) {
            val intent = Intent(context, VoiceService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_BOT, botName.orEmpty())
            stopAfterStart = false
            starting = startForegroundSafely { context.startForegroundService(intent) }
        }

        /** Asked for, and not yet in the foreground: stopped in between, Android would end the app for breaking its word. Main thread only. */
        private var starting = false
        private var stopAfterStart = false

        /** Redraws the notification of a running call; its button says what a tap will do. */
        fun refresh(context: Context) {
            runCatching { context.startService(Intent(context, VoiceService::class.java).setAction(ACTION_REFRESH)) }
        }

        /** Ends the service without starting it: startService from the background is an exception on 12+. */
        fun stop(context: Context) {
            if (starting) stopAfterStart = true else runCatching { context.stopService(Intent(context, VoiceService::class.java)) }
        }
    }
}
