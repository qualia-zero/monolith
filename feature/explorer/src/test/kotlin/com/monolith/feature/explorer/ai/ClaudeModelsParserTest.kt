package com.monolith.feature.explorer.ai

import com.monolith.core.model.AiProviderType
import com.monolith.core.model.AiSettings
import com.monolith.feature.explorer.ai.ClaudeAiProvider.RawClaudeModelDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeModelsParserTest {

    @Test
    fun `filterAndSortModels sorts folders Opus Sonnet Haiku and newest versions first`() {
        val descriptors = listOf(
            RawClaudeModelDescriptor(id = "claude-3-5-haiku-latest", displayName = "Claude 3.5 Haiku"),
            RawClaudeModelDescriptor(id = "claude-sonnet-4-20250514", displayName = "Claude Sonnet 4"),
            RawClaudeModelDescriptor(id = "claude-sonnet-4-6", displayName = "Claude Sonnet 4.6"),
            RawClaudeModelDescriptor(id = "claude-opus-4-20250514", displayName = "Claude Opus 4"),
            RawClaudeModelDescriptor(id = "claude-opus-4-6", displayName = "Claude Opus 4.6"),
            RawClaudeModelDescriptor(id = "claude-sonnet-4-5-20250929", displayName = "Claude Sonnet 4.5"),
        )

        val models = ClaudeAiProvider.filterAndSortModels(descriptors)

        assertEquals(
            listOf(
                "claude-opus-4-6",
                "claude-opus-4-20250514",
                "claude-sonnet-4-6",
                "claude-sonnet-4-5-20250929",
                "claude-sonnet-4-20250514",
                "claude-3-5-haiku-latest",
            ),
            models.map { it.id },
        )
    }

    @Test
    fun `filterAndSortModels reads dynamic thinking and effort capabilities`() {
        val descriptors = listOf(
            RawClaudeModelDescriptor(
                id = "claude-opus-4-7",
                displayName = "Claude Opus 4.7",
                maxTokens = 32000,
                hasCapabilities = true,
                thinkingSupported = true,
                adaptiveThinkingSupported = true,
                effortSupported = true,
                supportedEffortLevels = listOf("low", "medium", "high", "xhigh", "max"),
            ),
            RawClaudeModelDescriptor(
                id = "claude-3-5-haiku-20241022",
                displayName = "Claude 3.5 Haiku",
                hasCapabilities = true,
                thinkingSupported = false,
                effortSupported = false,
            ),
        )

        val models = ClaudeAiProvider.filterAndSortModels(descriptors)
        val opus47 = models.first { it.id == "claude-opus-4-7" }
        assertTrue(opus47.capabilities.usesAdaptiveThinking)
        assertEquals(listOf("low", "medium", "high", "xhigh", "max"), opus47.capabilities.supportedThinkingLevels.map { it.id })
        assertEquals("high", opus47.capabilities.defaultThinkingLevelId)
        assertEquals(32000, opus47.capabilities.defaultOutputTokenLimit)

        val haiku = models.first { it.id == "claude-3-5-haiku-20241022" }
        assertFalse(haiku.capabilities.usesAdaptiveThinking)
        assertTrue(haiku.capabilities.supportedThinkingLevels.isEmpty())
    }

    @Test
    fun `resolveRequestParams uses adaptive effort and omits temperature and top_p when thinking is active`() {
        val model = AiModelOption(
            id = "claude-opus-4-6",
            label = "Claude Opus 4.6",
            providerType = AiProviderType.CLAUDE,
            capabilities = AiModelCapabilities(
                supportedThinkingLevels = listOf(
                    ThinkingLevelOption("low", "Niedrig"),
                    ThinkingLevelOption("high", "Hoch"),
                ),
                defaultThinkingLevelId = "high",
                usesAdaptiveThinking = true,
            ),
        )
        val request = AiChatRequest(
            model = model,
            userText = "Hallo",
            attachments = emptyList(),
            history = emptyList(),
            previousInteractionId = null,
            currentDirectory = "/",
            settings = AiSettings(
                modelId = model.id,
                thinkingLevel = "high",
                temperature = 0.7f,
                topP = 0.9f,
            ),
        )

        val params = ClaudeAiProvider.resolveRequestParams(request)

        assertTrue(params.thinkingActive)
        assertTrue(params.usesAdaptive)
        assertEquals("high", params.effortId)
        assertNull(params.budgetTokens)
        assertNull(params.temperature)
        assertNull(params.topP)
    }

    @Test
    fun `resolveRequestParams never sends both temperature and top_p when thinking is off`() {
        val model = AiModelOption(
            id = "claude-3-5-haiku-latest",
            label = "Claude 3.5 Haiku",
            providerType = AiProviderType.CLAUDE,
            capabilities = AiModelCapabilities(supportedThinkingLevels = emptyList()),
        )
        val request = AiChatRequest(
            model = model,
            userText = "Hallo",
            attachments = emptyList(),
            history = emptyList(),
            previousInteractionId = null,
            currentDirectory = "/",
            settings = AiSettings(
                modelId = model.id,
                temperature = 0.6f,
                topP = 0.9f,
            ),
        )

        val params = ClaudeAiProvider.resolveRequestParams(request)

        assertFalse(params.thinkingActive)
        assertEquals(0.6, params.temperature ?: -1.0, 0.01)
        assertNull(params.topP)
    }
}
