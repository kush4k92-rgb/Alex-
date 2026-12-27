package com.vesper.assistant.core.phone_control

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.vesper.assistant.MainActivity
import com.vesper.assistant.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PendingConfirmation(
    val id: Long = System.currentTimeMillis(),
    val title: String,
    val detail: String,
    val actionLabel: String = "Allow"
)

/**
 * Foreground overlay service displaying:
 * 1. A sleek Deep Navy + Neon Cyan status pill at the top of the screen with a red STOP button.
 * 2. An explicit Allow / Cancel confirmation dialog over any app before sensitive actions.
 *
 * When Overlay permission is unavailable, confirmation falls back safely to [inAppConfirmation]
 * inside VESPER's Compose UI so the confirmation gate is NEVER bypassed.
 */
class VesperControlOverlayService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var pillView: View? = null
    private var pillTextView: TextView? = null
    private var confirmOverlayView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        instance = this
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                triggerStopFromUser()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_HIDE -> {
                removePill()
                removeConfirmDialog()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val status = intent?.getStringExtra(EXTRA_STATUS_TEXT) ?: "Running..."
                startForegroundCompat(status)
                showOrUpdatePill(status)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        removePill()
        removeConfirmDialog()
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun startForegroundCompat(statusText: String) {
        val notification = buildNotification(statusText)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            // Gracefully stay non-fatal if foreground start is blocked by OS state
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VesperControlOverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.overlay_stop_button), stopIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun showOrUpdatePill(statusText: String) {
        mainHandler.post {
            _activeStatusText.value = statusText
            if (!Settings.canDrawOverlays(this)) return@post
            val wm = windowManager ?: return@post

            val existing = pillTextView
            if (pillView != null && existing != null) {
                existing.text = "VESPER • $statusText"
                return@post
            }

            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(8), dp(10), dp(8))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(24).toFloat()
                    setColor(Color.parseColor("#EE080E1A"))
                    setStroke(dp(1), Color.parseColor("#8832DFF5"))
                }
                elevation = dp(8).toFloat()
            }

            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                    marginEnd = dp(8)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#32DFF5"))
                }
            }

            val label = TextView(this).apply {
                text = "VESPER • $statusText"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(10)
                }
            }

            val stopBtn = TextView(this).apply {
                text = getString(R.string.overlay_stop_button)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#EF4444"))
                }
                setOnClickListener { triggerStopFromUser() }
            }

            container.addView(dot)
            container.addView(label)
            container.addView(stopBtn)

            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                resources.displayMetrics.widthPixels - dp(32),
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(42)
            }

            try {
                wm.addView(container, params)
                pillView = container
                pillTextView = label
            } catch (_: Exception) {
                pillView = null
                pillTextView = null
            }
        }
    }

    private fun showConfirmOverlay(title: String, detail: String) {
        mainHandler.post {
            if (!Settings.canDrawOverlays(this)) return@post
            val wm = windowManager ?: return@post
            removeConfirmDialog()

            val backdrop = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#B8050912"))
                setPadding(dp(24), dp(24), dp(24), dp(24))
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(18), dp(20), dp(16))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.parseColor("#101828"))
                    setStroke(dp(1), Color.parseColor("#32DFF5"))
                }
            }

            val titleTv = TextView(this).apply {
                text = title
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }

            val detailTv = TextView(this).apply {
                text = detail
                setTextColor(Color.parseColor("#8A9BB2"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setPadding(0, dp(8), 0, dp(16))
            }

            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
            }

            val cancelBtn = TextView(this).apply {
                text = getString(R.string.overlay_action_cancel)
                setTextColor(Color.parseColor("#8A9BB2"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                setOnClickListener { resolvePendingConfirmation(false) }
            }

            val allowBtn = TextView(this).apply {
                text = getString(R.string.overlay_action_allow)
                setTextColor(Color.parseColor("#080E1A"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(20), dp(10), dp(20), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(10) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#32DFF5"))
                }
                setOnClickListener { resolvePendingConfirmation(true) }
            }

            btnRow.addView(cancelBtn)
            btnRow.addView(allowBtn)
            card.addView(titleTv)
            card.addView(detailTv)
            card.addView(btnRow)
            backdrop.addView(card)

            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )

            try {
                wm.addView(backdrop, params)
                confirmOverlayView = backdrop
            } catch (_: Exception) {
                confirmOverlayView = null
            }
        }
    }

    private fun removePill() {
        mainHandler.post {
            pillView?.let {
                try {
                    windowManager?.removeView(it)
                } catch (_: Exception) {
                }
            }
            pillView = null
            pillTextView = null
            _activeStatusText.value = null
        }
    }

    private fun removeConfirmDialog() {
        mainHandler.post {
            confirmOverlayView?.let {
                try {
                    windowManager?.removeView(it)
                } catch (_: Exception) {
                }
            }
            confirmOverlayView = null
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        private const val CHANNEL_ID = "vesper_control_overlay"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_STOP = "com.vesper.assistant.action.STOP_CONTROL"
        private const val ACTION_HIDE = "com.vesper.assistant.action.HIDE_OVERLAY"
        private const val EXTRA_STATUS_TEXT = "status_text"

        @Volatile
        private var instance: VesperControlOverlayService? = null

        @Volatile
        private var stopListener: (() -> Unit)? = null

        private var pendingDeferred: CompletableDeferred<Boolean>? = null

        private val _activeStatusText = MutableStateFlow<String?>(null)
        val activeStatusText: StateFlow<String?> = _activeStatusText.asStateFlow()

        private val _inAppConfirmation = MutableStateFlow<PendingConfirmation?>(null)
        val inAppConfirmation: StateFlow<PendingConfirmation?> = _inAppConfirmation.asStateFlow()

        fun setOnStopRequested(listener: (() -> Unit)?) {
            stopListener = listener
        }

        fun showStatus(context: Context, stepText: String) {
            _activeStatusText.value = stepText
            val intent = Intent(context.applicationContext, VesperControlOverlayService::class.java).apply {
                putExtra(EXTRA_STATUS_TEXT, stepText)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.applicationContext.startForegroundService(intent)
                } else {
                    context.applicationContext.startService(intent)
                }
            } catch (_: Exception) {
                // Keep in-app status text active even if background FGS start is restricted
            }
            instance?.showOrUpdatePill(stepText)
        }

        fun hide(context: Context) {
            _activeStatusText.value = null
            _inAppConfirmation.value = null
            val svc = instance
            if (svc != null) {
                val intent = Intent(context.applicationContext, VesperControlOverlayService::class.java).apply {
                    action = ACTION_HIDE
                }
                try {
                    context.applicationContext.startService(intent)
                } catch (_: Exception) {
                    svc.removePill()
                    svc.removeConfirmDialog()
                }
            }
        }

        suspend fun requestConfirmation(
            context: Context,
            title: String,
            detail: String
        ): Boolean {
            pendingDeferred?.cancel()
            val deferred = CompletableDeferred<Boolean>()
            pendingDeferred = deferred

            val canOverlay = Settings.canDrawOverlays(context)
            val svc = instance
            if (canOverlay && svc != null) {
                svc.showConfirmOverlay(title, detail)
            } else {
                _inAppConfirmation.value = PendingConfirmation(title = title, detail = detail)
            }

            return try {
                deferred.await()
            } finally {
                _inAppConfirmation.value = null
                instance?.removeConfirmDialog()
            }
        }

        fun resolvePendingConfirmation(allowed: Boolean) {
            _inAppConfirmation.value = null
            instance?.removeConfirmDialog()
            pendingDeferred?.complete(allowed)
            pendingDeferred = null
        }

        private fun triggerStopFromUser() {
            resolvePendingConfirmation(false)
            _activeStatusText.value = null
            stopListener?.invoke()
        }
    }
}
