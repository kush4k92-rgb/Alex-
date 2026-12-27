package com.example.core.phone_control

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.SmsManager
import android.os.Build
import java.util.Locale

data class ToolExecutionResult(
    val success: Boolean,
    val message: String,
    val missingPermission: String? = null
)

/**
 * Direct fast Android system & hardware tools that do not require screen navigation.
 */
object PhoneControlTools {

    fun openApp(context: Context, appQuery: String): ToolExecutionResult {
        val needle = appQuery.trim()
        if (needle.isEmpty()) return ToolExecutionResult(false, "Please tell me which app to open.")

        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val installed = try {
            pm.queryIntentActivities(launcherIntent, 0)
        } catch (_: Exception) {
            emptyList()
        }

        val match = matchAppCandidate(
            query = needle,
            candidates = installed.map { info ->
                val label = info.loadLabel(pm)?.toString().orEmpty()
                AppCandidate(label = label, packageName = info.activityInfo.packageName)
            }
        ) ?: return ToolExecutionResult(false, "I couldn't find an installed app matching \"$needle\".")

        val launch = pm.getLaunchIntentForPackage(match.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return ToolExecutionResult(false, "Unable to launch ${match.label}.")

        return try {
            context.startActivity(launch)
            ToolExecutionResult(true, "Opened ${match.label}.")
        } catch (_: Exception) {
            ToolExecutionResult(false, "Failed to open ${match.label}.")
        }
    }

    data class AppCandidate(val label: String, val packageName: String)

    fun matchAppCandidate(query: String, candidates: List<AppCandidate>): AppCandidate? {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return null

        // Exact label match first
        candidates.firstOrNull { it.label.lowercase(Locale.US) == q }?.let { return it }
        // Label starts with query
        candidates.firstOrNull { it.label.lowercase(Locale.US).startsWith(q) }?.let { return it }
        // Label contains query
        candidates.firstOrNull { it.label.lowercase(Locale.US).contains(q) }?.let { return it }
        // Package name contains compact query
        val compact = q.replace(" ", "")
        candidates.firstOrNull { it.packageName.lowercase(Locale.US).contains(compact) }?.let { return it }
        // Token overlap
        val qTokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        return candidates
            .map { candidate ->
                val labelLower = candidate.label.lowercase(Locale.US)
                val score = qTokens.count { labelLower.contains(it) }
                candidate to score
            }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    fun resolveContactNumber(context: Context, nameOrNumber: String): Pair<String, String?> {
        val trimmed = nameOrNumber.trim()
        val digitsOnly = trimmed.filter { it.isDigit() || it == '+' }
        if (digitsOnly.length >= 6 && digitsOnly.count { it.isDigit() } >= 6) {
            return trimmed to digitsOnly
        }
        if (!PermissionManager.arePermissionsGranted(context, listOf(Manifest.permission.READ_CONTACTS))) {
            return trimmed to null
        }

        return try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%$trimmed%")
            context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val displayName = cursor.getString(0).orEmpty().ifBlank { trimmed }
                    val number = cursor.getString(1).orEmpty().trim().ifBlank { null }
                    displayName to number
                } else {
                    trimmed to null
                }
            } ?: (trimmed to null)
        } catch (_: Exception) {
            trimmed to null
        }
    }

    fun makeCall(context: Context, targetNumber: String): ToolExecutionResult {
        if (!PermissionManager.arePermissionsGranted(context, listOf(Manifest.permission.CALL_PHONE))) {
            return ToolExecutionResult(
                success = false,
                message = "Phone & Calls permission is off. Enable it to place calls directly.",
                missingPermission = "Phone & Calls"
            )
        }
        val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:${Uri.encode(targetNumber)}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            ToolExecutionResult(true, "Calling $targetNumber.")
        } catch (e: Exception) {
            ToolExecutionResult(false, "Unable to place call: ${e.message ?: "unknown error"}")
        }
    }

    fun sendSms(context: Context, targetNumber: String, message: String): ToolExecutionResult {
        if (!PermissionManager.arePermissionsGranted(context, listOf(Manifest.permission.SEND_SMS))) {
            return ToolExecutionResult(
                success = false,
                message = "SMS Messages permission is off. Enable it to send texts directly.",
                missingPermission = "SMS Messages"
            )
        }
        return try {
            val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val parts = smsManager.divideMessage(message)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(targetNumber, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(targetNumber, null, message, null, null)
            }
            ToolExecutionResult(true, "SMS sent to $targetNumber.")
        } catch (e: Exception) {
            ToolExecutionResult(false, "Failed to send SMS: ${e.message ?: "unknown error"}")
        }
    }

    fun setBrightness(context: Context, percent: Int): ToolExecutionResult {
        if (!Settings.System.canWrite(context)) {
            return ToolExecutionResult(
                success = false,
                message = "Modify System Settings permission is off. Enable it to adjust brightness.",
                missingPermission = "Modify System Settings"
            )
        }
        val clamped = percent.coerceIn(5, 100)
        val raw = ((clamped / 100f) * 255f).toInt().coerceIn(10, 255)
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, raw)
            ToolExecutionResult(true, "Brightness set to $clamped%.")
        } catch (e: Exception) {
            ToolExecutionResult(false, "Unable to change brightness: ${e.message ?: "error"}")
        }
    }

    fun setVolume(context: Context, streamName: String, percent: Int): ToolExecutionResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val clamped = percent.coerceIn(0, 100)
        val stream = when (streamName.lowercase(Locale.US)) {
            "ring", "ringer" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "call", "voice" -> AudioManager.STREAM_VOICE_CALL
            "notification", "notifications" -> AudioManager.STREAM_NOTIFICATION
            else -> AudioManager.STREAM_MUSIC
        }
        return try {
            val max = audio.getStreamMaxVolume(stream)
            val level = ((clamped / 100f) * max).toInt().coerceIn(0, max)
            audio.setStreamVolume(stream, level, AudioManager.FLAG_SHOW_UI)
            ToolExecutionResult(true, "Set ${streamName.ifBlank { "media" }} volume to $clamped%.")
        } catch (e: SecurityException) {
            ToolExecutionResult(
                success = false,
                message = "Do Not Disturb Access permission is required to adjust ringer volume.",
                missingPermission = "Do Not Disturb Access"
            )
        } catch (e: Exception) {
            ToolExecutionResult(false, "Unable to adjust volume: ${e.message ?: "error"}")
        }
    }

    fun setDndMode(context: Context, mode: String): ToolExecutionResult {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (!nm.isNotificationPolicyAccessGranted) {
            return ToolExecutionResult(
                success = false,
                message = "Do Not Disturb Access permission is off. Enable it to switch silent, vibrate, ring, or DND.",
                missingPermission = "Do Not Disturb Access"
            )
        }
        return try {
            when (mode.lowercase(Locale.US)) {
                "dnd", "on", "priority" -> {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                    ToolExecutionResult(true, "Do Not Disturb turned on.")
                }
                "silent", "mute" -> {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
                    audio.ringerMode = AudioManager.RINGER_MODE_SILENT
                    ToolExecutionResult(true, "Phone switched to silent mode.")
                }
                "vibrate" -> {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                    audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    ToolExecutionResult(true, "Phone switched to vibrate mode.")
                }
                else -> {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                    audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
                    ToolExecutionResult(true, "Normal ring mode restored.")
                }
            }
        } catch (e: Exception) {
            ToolExecutionResult(false, "Unable to update sound mode: ${e.message ?: "error"}")
        }
    }

    fun toggleFlashlight(context: Context, turnOn: Boolean): ToolExecutionResult {
        if (!PermissionManager.arePermissionsGranted(context, listOf(Manifest.permission.CAMERA))) {
            return ToolExecutionResult(
                success = false,
                message = "Camera & Flashlight permission is off. Enable it to control the torch.",
                missingPermission = "Camera & Flashlight"
            )
        }
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val torchCameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ToolExecutionResult(false, "No flashlight hardware detected on this device.")
            cm.setTorchMode(torchCameraId, turnOn)
            ToolExecutionResult(true, if (turnOn) "Flashlight turned on." else "Flashlight turned off.")
        } catch (e: Exception) {
            ToolExecutionResult(false, "Unable to toggle flashlight: ${e.message ?: "error"}")
        }
    }

    fun setAlarm(context: Context, hour: Int, minute: Int, label: String): ToolExecutionResult {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, h)
            putExtra(AlarmClock.EXTRA_MINUTES, m)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label.take(60))
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            val hh = if (h == 0) 12 else if (h > 12) h - 12 else h
            val amPm = if (h < 12) "AM" else "PM"
            val mm = m.toString().padStart(2, '0')
            ToolExecutionResult(true, "Alarm set for $hh:$mm $amPm${if (label.isNotBlank()) " ($label)" else ""}.")
        } catch (_: Exception) {
            ToolExecutionResult(false, "No clock app available to set an alarm.")
        }
    }

    fun getActiveNotifications(context: Context, appFilter: String? = null): ToolExecutionResult {
        if (!PermissionManager.isNotificationAccessEnabled(context)) {
            return ToolExecutionResult(
                success = false,
                message = "Notification Access is off. Enable it in Permissions to read active notifications.",
                missingPermission = "Notification Access"
            )
        }
        val list = VesperNotificationService.readNotifications(appFilter)
        if (list.isEmpty()) {
            val target = appFilter?.takeIf { it.isNotBlank() }?.let { " from $it" }.orEmpty()
            return ToolExecutionResult(true, "No active notifications$target right now.")
        }
        val summary = list.take(8).joinToString("\n") { n ->
            val replyTag = if (n.canReply) " [can reply]" else ""
            "• ${n.appName} — ${n.sender}: ${n.message}$replyTag"
        }
        return ToolExecutionResult(true, "Active notifications:\n$summary")
    }
}
