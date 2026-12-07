package com.monolith.feature.explorer.ai

import com.monolith.feature.explorer.ai.GeminiInteractionsClient.RawModelDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiModelsParserTest {

    @Test
    fun `filterAndSortModels groups models into families excludes embeddings and sorts cleanly`() {
        val descriptors = listOf(
            RawModelDescriptor(
                name = "models/gemini-3.5-flash-lite",
                displayName = "Gemini 3.5 Flash-Lite",
                supportedGenerationMethods = listOf("generateContent", "countTokens"),
                thinking = true,
            ),
            RawModelDescriptor(
                name = "models/gemini-4-neon",
                displayName = "Gemini 4 Neon",
                supportedGenerationMethods = listOf("generateContent"),
                thinking = true,
            ),
            RawModelDescriptor(
                name = "models/gemini-embedding-001",
                displayName = "Gemini Embedding 001",
                supportedGenerationMethods = listOf("embedContent"),
            ),
            RawModelDescriptor(
                name = "models/gemini-3.8-flash-tts",
                displayName = "Gemini 3.8 Flash TTS",
                supportedGenerationMethods = listOf("generateContent"),
            ),
            RawModelDescriptor(
                name = "models/gemini-2.0-flash",
                displayName = "Gemini 2.0 Flash",
                supportedGenerationMethods = listOf("generateContent"),
                thinking = false,
            ),
            RawModelDescriptor(
                name = "models/gemini-4-neon",
                displayName = "Gemini 4 Neon Duplicate",
                supportedGenerationMethods = listOf("generateContent"),
            ),
            RawModelDescriptor(
                name = "models/gemini-4-carbon",
                displayName = "Gemini 4 Carbon",
                supportedGenerationMethods = listOf("generateContent"),
                thinking = true,
            ),
            RawModelDescriptor(
                name = "models/gemma-3-27b-it",
                displayName = "Gemma 3 27B",
                supportedGenerationMethods = listOf("generateContent"),
                thinking = false,
            ),
            RawModelDescriptor(
                name = "models/gemini-3.1-flash-lite-image",
                displayName = "Nano Banana",
                supportedGenerationMethods = listOf("generateContent"),
            ),
            RawModelDescriptor(
                name = "models/gemini-nano-banana-2.1",
                displayName = "Gemini Nano Banana 2.1",
                supportedGenerationMethods = listOf("generateContent"),
                thinking = true,
            ),
            RawModelDescriptor(
                name = "models/gemini-robotics-er-2-preview",
                displayName = "Gemini Robotics-ER 2",
                supportedGenerationMethods = listOf("generateContent"),
                thinking = true,
            ),
        )

        val parsed = GeminiInteractionsClient.filterAndSortModels(descriptors)
        assertEquals(
            listOf(
                "gemini-4-carbon" to GeminiModelFamily.GEMINI,
                "gemini-4-neon" to GeminiModelFamily.GEMINI,
                "gemini-3.5-flash-lite" to GeminiModelFamily.GEMINI,
                "gemini-2.0-flash" to GeminiModelFamily.GEMINI,
                "gemma-3-27b-it" to GeminiModelFamily.GEMMA,
                "gemini-3.1-flash-lite-image" to GeminiModelFamily.NANO_BANANA,
                "gemini-nano-banana-2.1" to GeminiModelFamily.NANO_BANANA,
                "gemini-3.8-flash-tts" to GeminiModelFamily.AUDIO_SPEECH,
                "gemini-robotics-er-2-preview" to GeminiModelFamily.OTHER,
            ),
            parsed.map { it.id to it.family },
        )

        val neon = parsed.first { it.id == "gemini-4-neon" }
        assertEquals(
            listOf("low", "medium", "high", "xhigh"),
            neon.supportedThinkingLevels.map { it.id },
        )

        val flashLite = parsed.first { it.id == "gemini-3.5-flash-lite" }
        assertEquals(
            listOf("minimal", "low", "medium", "high"),
            flashLite.supportedThinkingLevels.map { it.id },
        )

        val oldFlash = parsed.first { it.id == "gemini-2.0-flash" }
        assertTrue(oldFlash.supportedThinkingLevels.isEmpty())

        assertEquals("Gemini 4 Neon", neon.label)
        assertEquals("Gemma 3 27B IT", parsed.first { it.id == "gemma-3-27b-it" }.label)
        assertEquals("Gemini 3.8 Flash TTS", parsed.first { it.id == "gemini-3.8-flash-tts" }.label)
        assertEquals("Gemini Nano Banana 2.1", parsed.first { it.id == "gemini-nano-banana-2.1" }.label)
    }
}
