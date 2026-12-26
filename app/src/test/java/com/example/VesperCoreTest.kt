package com.example

import com.example.core.config.VoiceProvider
import com.example.core.personas.PersonaManager
import com.example.core.sessions.SessionRecord
import com.example.core.voice_engine.AudioPipeline
import com.example.core.voices.VoiceGender
import com.example.core.voices.VoiceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun personaManagerContainsThreePersonasWithMultilingualFluidity() {
        assertEquals(
            listOf("Senior Advisor", "Business Coach", "Strategy Mentor"),
            PersonaManager.personas.map { it.title }
        )
        val prompt = PersonaManager.buildSystemInstruction(
            persona = PersonaManager.findById("business_coach"),
            voice = VoiceRegistry.findById("marcus")
        )
        assertTrue(prompt.contains("Marcus"))
        assertTrue(prompt.contains("20–25 years"))
        assertTrue(prompt.contains("English, Hindi, or Hinglish"))
    }

    @Test
    fun sessionRecordFormattingAndTitleDerivationWorkCleanly() {
        assertEquals("4 min", SessionRecord.formatDuration(240L))
        assertEquals("35 sec", SessionRecord.formatDuration(35L))
        assertEquals("Today", SessionRecord.formatRelativeDate(1_000_000L, 1_000_000L))
        assertEquals(
            "Should we raise prices next",
            SessionRecord.deriveTitle("should we raise prices next quarter?", "Senior Advisor")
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
