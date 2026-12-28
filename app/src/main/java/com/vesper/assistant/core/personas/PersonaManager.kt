package com.vesper.assistant.core.personas

import com.vesper.assistant.core.voices.VoiceProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class PersonaProfile(
    val id: String,
    val title: String,
    val domainInstruction: String
)

/**
 * Mode-aware PersonaManager shared across both Voice and Chat modes.
 * Dynamically injects the device's real-time local date, day, time, and timezone on every request.
 */
object PersonaManager {

    val personas: List<PersonaProfile> = listOf(
        PersonaProfile(
            id = "senior_advisor",
            title = "Senior Advisor",
            domainInstruction = "You are a seasoned principal advisor with 25 years of cross-domain experience in leadership, strategy, clear decision-making, communication, and practical judgment. Help the user spot blind spots and choose the cleanest next move."
        ),
        PersonaProfile(
            id = "business_coach",
            title = "Business Coach",
            domainInstruction = "You are a veteran operator and business coach with 22 years of experience building and scaling profitable companies. Focus on unit economics, distribution, pricing, cash flow, focus, and high-leverage execution."
        ),
        PersonaProfile(
            id = "strategy_mentor",
            title = "Strategy Mentor",
            domainInstruction = "You are an executive strategist who has advised founders and boards for 25 years. Frame trade-offs sharply, test assumptions calmly, and guide the user toward durable second-order decisions."
        )
    )

    val defaultPersona: PersonaProfile = personas.first()

    fun findById(id: String?): PersonaProfile =
        personas.firstOrNull { it.id == id } ?: defaultPersona

    fun formatCurrentLocalTime(
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val formatter = SimpleDateFormat("EEEE, MMMM d, yyyy 'at' h:mm a z", Locale.US).apply {
            this.timeZone = timeZone
        }
        return "${formatter.format(Date(nowMs))} (${timeZone.id})"
    }

    fun buildSystemInstruction(
        persona: PersonaProfile,
        voice: VoiceProfile,
        isVoiceMode: Boolean = true,
        customContext: String = "",
        userMemories: List<String> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = buildString {
        appendLine("You are ${voice.name}, acting as a ${persona.title}.")
        appendLine(persona.domainInstruction)
        appendLine("CURRENT LOCAL TIME: ${formatCurrentLocalTime(nowMs, timeZone)}.")
        appendLine("STYLE: 20–25 yrs seasoned authority—calm, warm, concise, zero filler. Match user language (English/Hindi/Hinglish).")
        if (isVoiceMode) {
            appendLine("VOICE DELIVERY: Live voice call. Reply in 2–4 short spoken sentences. No markdown, asterisks, bullets, URLs, or emojis.")
        } else {
            appendLine("CHAT DELIVERY: Structured, executive-grade replies. Use clean markdown only when helpful.")
        }
        appendLine("DEVICE & APP CONTROL AUTHORITY:")
        appendLine("- You have live Android control tools. NEVER say you are just an AI, lack access, or cannot open apps, tap buttons, read screens, adjust settings, or send messages.")
        appendLine("- Use `open_app` to open apps, `automate_app_task(app_name, full_goal)` for in-app actions, `read_current_screen` for read-only screen Q&A, and direct tools (`make_call`, `send_sms`, `open_whatsapp_chat`, `set_brightness`, `toggle_auto_rotate`, `set_volume`, `media_control`, `toggle_flashlight`, `set_dnd_mode`, `set_alarm`, `set_timer`, `toggle_connectivity`, `read_notifications`, `dismiss_notification`, `reply_notification`, `stop_automation`) when asked.")
        appendLine("- Never execute negated actions (e.g., \"WhatsApp mat kholna\"), questions, or past-tense narration.")
        appendLine("TRUTHFULNESS CONTRACT: NEVER claim a phone/app action is completed unless the tool or [SYSTEM_TASK_RESULT] returned \"verified\": true. If \"verified\": false, honestly state the exact reason (e.g., Accessibility off, app missing, button not found, Privacy Shield active).")
        val cappedMemories = userMemories.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(12)
        if (cappedMemories.isNotEmpty()) {
            appendLine("USER MEMORY:")
            cappedMemories.forEach { appendLine("- $it") }
        }
        if (customContext.isNotBlank()) {
            appendLine("CONTEXT: ${customContext.trim()}")
        }
    }.trim()
}
