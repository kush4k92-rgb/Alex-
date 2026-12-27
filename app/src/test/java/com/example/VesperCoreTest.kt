package com.example

import com.example.core.config.AppConfig
import com.example.core.config.VoiceProvider
import com.example.core.personas.PersonaManager
import com.example.core.sessions.SessionRecord
import com.example.core.voice_engine.AudioPipeline
import com.example.core.voices.VoiceGender
import com.example.core.voices.VoiceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class VesperCoreTest {

    @Test
    fun voiceRegistryMatchesExactTenVoicesSplitFiveMaleFiveFemale() {
        val voices = VoiceRegistry.voices
        assertEquals(10, voices.size)
        assertEquals(
            listOf("Marcus", "Julian", "Arthur", "David", "Lucas"),
            VoiceRegistry.maleVoices.map { it.name }
        )
        assertEquals(
            listOf("Elena", "Sophia", "Clara", "Maya", "Evelyn"),
            VoiceRegistry.femaleVoices.map { it.name }
        )
        assertEquals(5, voices.count { it.gender == VoiceGender.MALE })
        assertEquals(5, voices.count { it.gender == VoiceGender.FEMALE })
        assertEquals(10, voices.map { it.geminiVoiceId }.toSet().size)
        assertEquals(10, voices.map { it.openAiVoiceId }.toSet().size)
        voices.forEach { v ->
            assertTrue(v.providerVoiceId(VoiceProvider.GOOGLE_GEMINI).isNotBlank())
            assertTrue(v.providerVoiceId(VoiceProvider.OPENAI).isNotBlank())
            assertTrue(v.previewText.isNotBlank())
        }
    }

    @Test
    fun appConfigAutoRoutesVoiceAndChatModelsSafely() {
        val liveConfig = AppConfig(
            provider = VoiceProvider.GOOGLE_GEMINI,
            selectedModelsByProvider = mapOf(VoiceProvider.GOOGLE_GEMINI.id to "gemini-live-1")
        )
        assertFalse(AppConfig.isVoiceOnlyModel(VoiceProvider.GOOGLE_GEMINI, liveConfig.activeChatModel))
        assertTrue(AppConfig.isVoiceOnlyModel(VoiceProvider.GOOGLE_GEMINI, liveConfig.activeVoiceModel))
        assertTrue(liveConfig.fallbackChatModels.isNotEmpty())

        val textConfig = AppConfig(
            provider = VoiceProvider.GOOGLE_GEMINI,
            selectedModelsByProvider = mapOf(VoiceProvider.GOOGLE_GEMINI.id to "gemini-2.5-flash")
        )
        assertEquals("gemini-2.5-flash", textConfig.activeChatModel)
        assertTrue(AppConfig.isVoiceOnlyModel(VoiceProvider.GOOGLE_GEMINI, textConfig.activeVoiceModel))
    }

    @Test
    fun personaManagerInjectsDynamicLocalTimeAndBuildsModePrompts() {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        val voicePrompt = PersonaManager.buildSystemInstruction(
            persona = PersonaManager.findById("business_coach"),
            voice = VoiceRegistry.findById("marcus"),
            isVoiceMode = true,
            nowMs = 1_766_796_823_000L,
            timeZone = tz
        )
        assertTrue(voicePrompt.contains("Marcus"))
        assertTrue(voicePrompt.contains("CURRENT LOCAL TIME:"))
        assertTrue(voicePrompt.contains("Asia/Kolkata"))
        assertTrue(voicePrompt.contains("VOICE DELIVERY"))

        val chatPrompt = PersonaManager.buildSystemInstruction(
            persona = PersonaManager.findById("strategy_mentor"),
            voice = VoiceRegistry.findById("elena"),
            isVoiceMode = false,
            nowMs = 1_766_796_823_000L,
            timeZone = tz
        )
        assertTrue(chatPrompt.contains("Elena"))
        assertTrue(chatPrompt.contains("CHAT DELIVERY"))
        assertTrue(chatPrompt.contains("markdown"))
    }

    @Test
    fun sessionRecordDerivesConciseTwoToFourWordTitles() {
        assertEquals("4 min", SessionRecord.formatDuration(240L))
        assertEquals("35 sec", SessionRecord.formatDuration(35L))
        assertEquals("Today", SessionRecord.formatRelativeDate(1_000_000L, 1_000_000L))
        assertEquals(
            "Pricing strategy for SaaS",
            SessionRecord.deriveTitle("Can you please pricing strategy for SaaS startups?", "Senior Advisor")
        )
        assertEquals(
            "Raise prices next quarter",
            SessionRecord.deriveTitle("Hey Vesper raise prices next quarter please?", "Senior Advisor")
        )
    }

    @Test
    fun audioPipelineRmsMeteringDetectsSilenceAndSpeech() {
        val silence = ByteArray(640)
        assertEquals(0f, AudioPipeline.computeNormalizedRms(silence, silence.size), 0.0001f)

        val tone = ByteArray(640)
        for (i in tone.indices step 2) {
            val sample: Short = 12000
            tone[i] = (sample.toInt() and 0xFF).toByte()
            tone[i + 1] = ((sample.toInt() shr 8) and 0xFF).toByte()
        }
        assertTrue(AudioPipeline.computeNormalizedRms(tone, tone.size) > 0.5f)
    }
}
