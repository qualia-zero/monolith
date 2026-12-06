package com.monolith.feature.explorer.ai

import com.monolith.feature.explorer.ai.GeminiInteractionsClient.RawModelDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiModelsParserTest {

    @Test
    fun `filterAndSortModels filters non-chat models deduplicates and sorts newest first`() {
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
                name = "models/gemini-3.1-flash-lite-image",
                displayName = "Nano Banana",
                supportedGenerationMethods = listOf("generateContent"),
            ),
        )

        val parsed = GeminiInteractionsClient.filterAndSortModels(descriptors)
        assertEquals(
            listOf(
                "gemini-4-carbon",
                "gemini-4-neon",
                "gemini-3.5-flash-lite",
                "gemini-2.0-flash",
            ),
            parsed.map { it.id },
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
    }
}
