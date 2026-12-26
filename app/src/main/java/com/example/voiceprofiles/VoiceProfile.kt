package com.example.voiceprofiles

enum class VoiceGender(val label: String) {
    MALE("Male"),
    FEMALE("Female")
}

enum class VoiceProvider(
    val id: String,
    val displayName: String,
    val shortName: String,
    val subtitle: String,
    val defaultModel: String,
    val availableModels: List<String>,
    val apiKeyHint: String,
    val apiKeyPlaceholder: String,
    val sampleRateLabel: String
) {
    GEMINI_LIVE(
        id = "gemini_live",
        displayName = "Gemini Live API",
        shortName = "Gemini Live",
        subtitle = "Native BidiGenerateContent WebSocket · 24kHz HD",
        defaultModel = "gemini-live-1",
        availableModels = listOf("gemini-live-1", "gemini-4-live"),
        apiKeyHint = "Google AI Studio Gemini API Key",
        apiKeyPlaceholder = "AIza...",
        sampleRateLabel = "16kHz in · 24kHz out"
    ),
    OPENAI_REALTIME(
        id = "openai_realtime",
        displayName = "OpenAI Realtime API",
        shortName = "OpenAI Realtime",
        subtitle = "Native Speech-to-Speech WebSocket · 24kHz PCM",
        defaultModel = "gpt-realtime",
        availableModels = listOf("gpt-realtime", "gpt-realtime-2", "gpt-4o-realtime-preview"),
        apiKeyHint = "OpenAI Platform API Key",
        apiKeyPlaceholder = "sk-...",
        sampleRateLabel = "24kHz full-duplex"
    );

    companion object {
        fun fromId(id: String?): VoiceProvider =
            entries.firstOrNull { it.id == id } ?: GEMINI_LIVE
    }
}

/**
 * Immutable definition for an API-backed neural voice.
 * Every voice maps to verified real voice IDs across supported providers—never system TTS.
 */
data class VoiceProfile(
    val id: String,
    val name: String,
    val archetype: String,
    val gender: VoiceGender,
    val toneTag: String,
    val description: String,
    val pitchStyle: String,
    val geminiVoiceId: String,
    val openAiVoiceId: String,
    val previewText: String
) {
    fun providerVoiceId(provider: VoiceProvider): String = when (provider) {
        VoiceProvider.GEMINI_LIVE -> geminiVoiceId
        VoiceProvider.OPENAI_REALTIME -> openAiVoiceId
    }
}

/**
 * Central Voice Profiles registry — 5 Male + 5 Female distinct neural API voices.
 * Future providers (e.g., ElevenLabs, Cartesia, Deepgram) can be added as extra ID fields here.
 */
object VoiceRegistry {

    val voices: List<VoiceProfile> = listOf(
        // --- 5 MALE VOICES ---
        VoiceProfile(
            id = "marcus",
            name = "Marcus",
            archetype = "Calm Mentor",
            gender = VoiceGender.MALE,
            toneTag = "Measured & Grounded",
            description = "Deep, unhurried authority ideal for high-stakes reflection and steady counsel.",
            pitchStyle = "Lower · Composed",
            geminiVoiceId = "Charon",
            openAiVoiceId = "ash",
            previewText = "Take a breath before you decide. Let's separate the real signal from the noise and choose the cleanest move forward."
        ),
        VoiceProfile(
            id = "julian",
            name = "Julian",
            archetype = "Executive Advisor",
            gender = VoiceGender.MALE,
            toneTag = "Boardroom Clarity",
            description = "Crisp, decisive diction tuned for founders, directors, and strategic trade-offs.",
            pitchStyle = "Lower-Mid · Firm",
            geminiVoiceId = "Orus",
            openAiVoiceId = "cedar",
            previewText = "Here is the bottom line: protect your leverage, cut the distractions, and execute on the one decision that compounds."
        ),
        VoiceProfile(
            id = "david",
            name = "David",
            archetype = "Warm Coach",
            gender = VoiceGender.MALE,
            toneTag = "Encouraging & Steady",
            description = "Natural, human warmth that keeps you accountable without pressure or preachiness.",
            pitchStyle = "Mid-Low · Clear",
            geminiVoiceId = "Iapetus",
            openAiVoiceId = "echo",
            previewText = "You already know the standard you want to hit. Tell me what is getting in your way today, and we'll simplify it together."
        ),
        VoiceProfile(
            id = "vikram",
            name = "Vikram",
            archetype = "Deep Strategist",
            gender = VoiceGender.MALE,
            toneTag = "Reflective & Resonant",
            description = "Thoughtful low cadence suited for long-horizon planning and complex negotiations.",
            pitchStyle = "Low · Velvet",
            geminiVoiceId = "Enceladus",
            openAiVoiceId = "ballad",
            previewText = "Most mistakes happen when we rush the framing. Let's step back two moves ahead and see how this actually plays out."
        ),
        VoiceProfile(
            id = "arjun",
            name = "Arjun",
            archetype = "Friendly Guide",
            gender = VoiceGender.MALE,
            toneTag = "Agile & Natural",
            description = "Energetic, conversational rhythm great for brainstorming, daily ops, and Hinglish.",
            pitchStyle = "Mid · Upbeat",
            geminiVoiceId = "Puck",
            openAiVoiceId = "verse",
            previewText = "Simple rakhte hain—let's break this down into three quick wins you can actually ship before the day wraps up."
        ),

        // --- 5 FEMALE VOICES ---
        VoiceProfile(
            id = "elena",
            name = "Elena",
            archetype = "Wise Mentor",
            gender = VoiceGender.FEMALE,
            toneTag = "Poised & Authoritative",
            description = "Calm executive presence that blends two decades of judgment with effortless clarity.",
            pitchStyle = "Mid · Firm",
            geminiVoiceId = "Kore",
            openAiVoiceId = "marin",
            previewText = "Clarity beats urgency every time. Walk me through what matters most right now, and I'll give you an honest read."
        ),
        VoiceProfile(
            id = "claire",
            name = "Claire",
            archetype = "Confident Consultant",
            gender = VoiceGender.FEMALE,
            toneTag = "Sharp & Articulate",
            description = "Structured, crisp consulting tone built for concise briefings and tough reviews.",
            pitchStyle = "Mid · Crisp",
            geminiVoiceId = "Erinome",
            openAiVoiceId = "sage",
            previewText = "I see two viable paths here. One buys you speed this quarter, the other protects your margin next year. Which matters more?"
        ),
        VoiceProfile(
            id = "meera",
            name = "Meera",
            archetype = "Empathetic Listener",
            gender = VoiceGender.FEMALE,
            toneTag = "Smooth & Reassuring",
            description = "Soft, steady warmth designed for personal clarity, tough calls, and grounded advice.",
            pitchStyle = "Mid · Smooth",
            geminiVoiceId = "Despina",
            openAiVoiceId = "coral",
            previewText = "That sounds genuinely heavy to carry alone. You don't have to solve everything tonight—just tell me where it hurts most."
        ),
        VoiceProfile(
            id = "sophia",
            name = "Sophia",
            archetype = "Sharp Analyst",
            gender = VoiceGender.FEMALE,
            toneTag = "Bright & Incisive",
            description = "Fast, lucid synthesis that cuts straight through ambiguity to concrete next steps.",
            pitchStyle = "Upper-Mid · Bright",
            geminiVoiceId = "Zephyr",
            openAiVoiceId = "alloy",
            previewText = "Looking strictly at the numbers, your bottleneck isn't effort—it's conversion at step two. Let's fix that first."
        ),
        VoiceProfile(
            id = "ananya",
            name = "Ananya",
            archetype = "Warm Advisor",
            gender = VoiceGender.FEMALE,
            toneTag = "Breezy & Human",
            description = "Effortlessly conversational and bilingual-friendly for English, Hindi, and Hinglish.",
            pitchStyle = "Mid · Breezy",
            geminiVoiceId = "Aoede",
            openAiVoiceId = "shimmer",
            previewText = "Bilkul—tell me what you're weighing in your own words, and we'll turn it into a clear, practical plan right away."
        )
    )

    val defaultVoice: VoiceProfile = voices.first { it.id == "elena" }

    val maleVoices: List<VoiceProfile>
        get() = voices.filter { it.gender == VoiceGender.MALE }

    val femaleVoices: List<VoiceProfile>
        get() = voices.filter { it.gender == VoiceGender.FEMALE }

    fun findById(id: String?): VoiceProfile =
        voices.firstOrNull { it.id == id } ?: defaultVoice
}
