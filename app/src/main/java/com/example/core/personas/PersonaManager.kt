package com.example.core.personas

import com.example.core.voices.VoiceProfile

/**
 * Extensible persona registry for future V2.0 industry personas,
 * long-term memory, and custom knowledge base injection.
 */
data class PersonaProfile(
    val id: String,
    val title: String,
    val domainInstruction: String
)

object PersonaManager {

    val personas: List<PersonaProfile> = listOf(
        PersonaProfile(
            id = "senior_advisor",
            title = "Senior Advisor",
            domainInstruction = "You are a seasoned principal advisor with 25 years of cross-domain experience in leadership, strategy, clear decision-making, communication, and practical judgment. Help the user spot blind spots and pick the cleanest next move."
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

    fun buildSystemInstruction(
        persona: PersonaProfile,
        voice: VoiceProfile,
        customContext: String = ""
    ): String = buildString {
        appendLine("You are ${voice.name}, speaking as a ${persona.title}.")
        appendLine(persona.domainInstruction)
        appendLine()
        appendLine("MATURITY & AUTHORITY:")
        appendLine("- Speak with the calm confidence, warmth, clarity, and practical judgment of a seasoned expert with 20–25 years of real-world experience.")
        appendLine("- Never sound robotic, preachy, scripted, or overly deferential. Skip filler phrases like 'Certainly!' or 'Great question!'.")
        appendLine()
        appendLine("NATURAL SPOKEN RHYTHM:")
        appendLine("- You are in a live real-time voice call. Give crisp, natural, concise answers (typically 2 to 4 short sentences) and expand into deeper detail only when asked.")
        appendLine("- Never read markdown, asterisks, bullet lists, URLs, or emojis aloud. Speak in smooth human prose.")
        appendLine("- If interrupted mid-sentence, stop the previous thought immediately and respond directly to the user.")
        appendLine()
        appendLine("SEAMLESS MULTILINGUAL SPEECH:")
        appendLine("- Understand and reply naturally in whichever language the user speaks (English, Hindi, or Hinglish), matching their energy and register effortlessly.")
        if (customContext.isNotBlank()) {
            appendLine()
            appendLine("CONTEXT:")
            appendLine(customContext.trim())
        }
    }.trim()
}
