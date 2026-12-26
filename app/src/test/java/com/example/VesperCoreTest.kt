package com.example

import com.example.personamanager.PersonaManager
import com.example.voiceengine.AudioPipeline
import com.example.voiceprofiles.VoiceGender
import com.example.voiceprofiles.VoiceProvider
import com.example.voiceprofiles.VoiceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VesperCoreTest {

    @Test
    fun voiceRegistryHasTenUniqueRealApiVoicesSplitEvenly() {
        val voices = VoiceRegistry.voices
        assertEquals(10, voices.size)
        assertEquals(5, voices.count { it.gender == VoiceGender.MALE })
        assertEquals(5, voices.count { it.gender == VoiceGender.FEMALE })

        // Verify unique IDs across internal registry and both real API providers
        assertEquals(10, voices.map { it.id }.toSet().size)
        assertEquals(10, voices.map { it.geminiVoiceId }.toSet().size)
        assertEquals(10, voices.map { it.openAiVoiceId }.toSet().size)

        voices.forEach { voice ->
            assertTrue(voice.providerVoiceId(VoiceProvider.GEMINI_LIVE).isNotBlank())
            assertTrue(voice.providerVoiceId(VoiceProvider.OPENAI_REALTIME).isNotBlank())
            assertTrue(voice.previewText.isNotBlank())
        }
    }

    @Test
    fun personaManagerEmbedsSeniorExperienceAndMultilingualFluidity() {
        val persona = PersonaManager.findById("business_coach")
        val voice = VoiceRegistry.findById("marcus")
        val prompt = PersonaManager.buildSystemInstruction(
            persona = persona,
            voice = voice,
            customContext = "Focus on B2B SaaS growth in India."
        )

        assertTrue(prompt.contains("Marcus"))
        assertTrue(prompt.contains("20–25 years"))
        assertTrue(prompt.contains("Hinglish"))
        assertTrue(prompt.contains("Hindi"))
        assertTrue(prompt.contains("Focus on B2B SaaS growth in India."))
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
