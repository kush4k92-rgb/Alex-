package com.vesper.assistant.core.voice_engine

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
import androidx.core.app.NotificationCompat
import com.vesper.assistant.MainActivity
import com.vesper.assistant.R

/**
 * Dedicated microphone ForegroundService keeping VESPER's live voice WebSocket
 * and AudioRecord/AudioTrack pipeline alive when VESPER launches or operates
 * other apps in the background.
 */
class VesperVoiceForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_END_CALL -> {
                endCallListener?.invoke()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT)
                    ?.takeIf { it.isNotBlank() }
                    ?: getString(R.string.call_listening)
                startForegroundCompat(statusText)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun startForegroundCompat(statusText: String) {
        val notification = buildNotification(statusText)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            // Keep app responsive even if OS denies background FGS promotion
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val endCallIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VesperVoiceForegroundService::class.java).apply {
                action = ACTION_END_CALL
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(getString(R.string.voice_fgs_title))
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.voice_fgs_end_call), endCallIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.voice_fgs_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "vesper_live_voice"
        private const val NOTIFICATION_ID = 4202
        private const val ACTION_START_OR_UPDATE = "com.vesper.assistant.action.VOICE_FGS_START"
        private const val ACTION_END_CALL = "com.vesper.assistant.action.VOICE_FGS_END_CALL"
        private const val ACTION_STOP = "com.vesper.assistant.action.VOICE_FGS_STOP"
        private const val EXTRA_STATUS_TEXT = "extra_status_text"

        @Volatile
        private var instance: VesperVoiceForegroundService? = null

        @Volatile
        private var endCallListener: (() -> Unit)? = null

        fun setOnEndCallRequested(listener: (() -> Unit)?) {
            endCallListener = listener
        }

        fun startOrUpdate(context: Context, statusText: String) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, VesperVoiceForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_STATUS_TEXT, statusText)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            } catch (_: Exception) {
                // Non-fatal fallback if OS blocks service start
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            if (instance != null) {
                val intent = Intent(appCtx, VesperVoiceForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
                try {
                    appCtx.startService(intent)
                } catch (_: Exception) {
                    try {
                        appCtx.stopService(Intent(appCtx, VesperVoiceForegroundService::class.java))
                    } catch (_: Exception) {
                    }
                }
            } else {
                try {
                    appCtx.stopService(Intent(appCtx, VesperVoiceForegroundService::class.java))
                } catch (_: Exception) {
                }
            }
        }
    }
}
