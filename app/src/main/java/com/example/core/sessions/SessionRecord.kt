package com.example.core.sessions

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SessionMessage(
    val role: String, // "user" or "assistant"
    val text: String,
    val attachmentName: String? = null
)

data class SessionRecord(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val timestampMs: Long,
    val durationSeconds: Long,
    val voiceName: String,
    val personaTitle: String,
    val messages: List<SessionMessage>
) {
    val subtitle: String
        get() = "${formatRelativeDate(timestampMs)} • ${formatDuration(durationSeconds)}"

    companion object {
        fun formatRelativeDate(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
            val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
            val calTarget = Calendar.getInstance().apply { timeInMillis = timestampMs }
            val sameYear = calNow.get(Calendar.YEAR) == calTarget.get(Calendar.YEAR)
            val dayDiff = calNow.get(Calendar.DAY_OF_YEAR) - calTarget.get(Calendar.DAY_OF_YEAR)
            return when {
                sameYear && dayDiff == 0 -> "Today"
                sameYear && dayDiff == 1 -> "Yesterday"
                else -> SimpleDateFormat("MMM d", Locale.US).format(Date(timestampMs))
            }
        }

        fun formatDuration(durationSeconds: Long): String {
            if (durationSeconds < 60L) {
                val secs = durationSeconds.coerceAtLeast(1L)
                return "$secs sec"
            }
            val mins = ((durationSeconds + 30L) / 60L).coerceAtLeast(1L)
            return "$mins min"
        }

        fun deriveTitle(firstUserText: String?, personaTitle: String): String {
            val cleaned = firstUserText
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.trimEnd('.', '?', '!', ',')
                .orEmpty()
            if (cleaned.isEmpty()) return "$personaTitle Session"

            val fillerPrefixes = listOf(
                "can you please ", "could you please ", "would you please ",
                "can you ", "could you ", "please ", "tell me ", "explain ",
                "help me ", "what is ", "what are ", "how do i ", "how can i ",
                "hey vesper ", "hi vesper ", "hello vesper ", "hey ", "hi ", "hello "
            )
            var normalized = cleaned
            val lower = normalized.lowercase(Locale.US)
            for (prefix in fillerPrefixes) {
                if (lower.startsWith(prefix)) {
                    normalized = normalized.substring(prefix.length).trim()
                    break
                }
            }
            val words = normalized.split(" ").filter { it.isNotBlank() }
            if (words.isEmpty()) return "$personaTitle Session"
            val title = words.take(4).joinToString(" ")
            return title.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString()
            }
        }
    }
}
