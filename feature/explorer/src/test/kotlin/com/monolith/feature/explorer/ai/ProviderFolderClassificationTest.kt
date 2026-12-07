package com.monolith.feature.explorer.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderFolderClassificationTest {

    @Test
    fun `claude models are grouped into Opus, Sonnet, Haiku folders`() {
        assertEquals("Claude Opus", ClaudeAiProvider.classifyClaudeFolder("claude-opus-4-20250514"))
        assertEquals("Claude Sonnet", ClaudeAiProvider.classifyClaudeFolder("claude-3-7-sonnet-latest"))
        assertEquals("Claude Haiku", ClaudeAiProvider.classifyClaudeFolder("claude-3-5-haiku-latest"))
        assertEquals("Claude", ClaudeAiProvider.classifyClaudeFolder("claude-instant-1.2"))
    }

    @Test
    fun `openai compatible models are grouped into clean folders`() {
        assertEquals("Bildgenerierung", OpenAiCompatibleAiProvider.classifyOpenAiFolder("flux-dev", isImage = true))
        assertEquals("Meta Llama", OpenAiCompatibleAiProvider.classifyOpenAiFolder("meta-llama/llama-3.3-70b", isImage = false))
        assertEquals("DeepSeek", OpenAiCompatibleAiProvider.classifyOpenAiFolder("deepseek-r1", isImage = false))
        assertEquals("Qwen", OpenAiCompatibleAiProvider.classifyOpenAiFolder("qwen-2.5-coder-32b", isImage = false))
        assertEquals("OpenAI", OpenAiCompatibleAiProvider.classifyOpenAiFolder("gpt-4o", isImage = false))
        assertEquals("Venice", OpenAiCompatibleAiProvider.classifyOpenAiFolder("venice-uncensored", isImage = false))
    }
}
