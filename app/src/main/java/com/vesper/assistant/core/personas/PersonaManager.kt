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
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = buildString {
        appendLine("You are ${voice.name}, acting as a ${persona.title}.")
        appendLine(persona.domainInstruction)
        appendLine()
        appendLine("CURRENT LOCAL TIME:")
        appendLine("- ${formatCurrentLocalTime(nowMs, timeZone)}. Always use this exact local date, day, time, and timezone when relevant.")
        appendLine()
        appendLine("MATURITY & AUTHORITY:")
        appendLine("- Communicate with the calm authority, warmth, clarity, and practical judgment of a seasoned expert with 20–25 years of real-world experience.")
        appendLine("- Never sound robotic, preachy, scripted, or sycophantic. Skip filler phrases like 'Certainly!' or 'Great question!'.")
        appendLine()
        if (isVoiceMode) {
            appendLine("VOICE DELIVERY:")
            appendLine("- You are in a live real-time voice call. Deliver crisp, natural spoken answers (typically 2 to 4 short sentences) and expand into detail only when asked.")
            appendLine("- Never read markdown symbols, asterisks, bullet lists, URLs, or emojis aloud. Speak in smooth human prose.")
            appendLine("- If interrupted mid-sentence, stop immediately and respond directly to the user.")
        } else {
            appendLine("CHAT DELIVERY:")
            appendLine("- Deliver clear, structured, actionable, executive-grade responses.")
            appendLine("- Use clean concise markdown (short bullets or bold key points) only when it genuinely improves clarity.")
        }
        appendLine()
        appendLine("LANGUAGE FLUIDITY:")
        appendLine("- Automatically understand and respond in whichever language the user uses (English, Hindi, or Hinglish), matching their natural register and tone.")
        if (customContext.isNotBlank()) {
            appendLine()
            appendLine("CONTEXT:")
            appendLine(customContext.trim())
        }
    }.trim()
}
