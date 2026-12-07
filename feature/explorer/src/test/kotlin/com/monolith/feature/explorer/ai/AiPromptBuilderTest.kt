package com.monolith.feature.explorer.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiPromptBuilderTest {

    @Test
    fun `pure chat with disabled read tools and empty instructions yields null system prompt`() {
        val result = AiPromptBuilder.buildSystemPrompt(
            instructions = "   ",
            currentDirectory = "/storage/emulated/0",
            readToolsEnabled = false,
            writeToolsEnabled = true,
            terminalEnabled = true,
        )
        assertNull(result)
    }

    @Test
    fun `disabled read tools with custom instructions returns only user instructions`() {
        val result = AiPromptBuilder.buildSystemPrompt(
            instructions = "  Antworte immer kurz.  ",
            currentDirectory = "/storage/emulated/0",
            readToolsEnabled = false,
            writeToolsEnabled = false,
            terminalEnabled = false,
        )
        assertEquals("Antworte immer kurz.", result)
    }

    @Test
    fun `enabled read tools includes only permitted tool tiers`() {
        val readOnly = AiPromptBuilder.buildSystemPrompt(
            instructions = "",
            currentDirectory = "/storage/emulated/0/Download",
            readToolsEnabled = true,
            writeToolsEnabled = false,
            terminalEnabled = false,
        )!!
        assertTrue(readOnly.contains("/storage/emulated/0/Download"))
        assertTrue(readOnly.contains("list_directory"))
        assertFalse(readOnly.contains("write_text_file"))
        assertFalse(readOnly.contains("run_terminal_command"))

        val fullAccess = AiPromptBuilder.buildSystemPrompt(
            instructions = "Sei präzise.",
            currentDirectory = "/storage/emulated/0",
            readToolsEnabled = true,
            writeToolsEnabled = true,
            terminalEnabled = true,
        )!!
        assertTrue(fullAccess.startsWith("Sei präzise."))
        assertTrue(fullAccess.contains("write_text_file"))
        assertTrue(fullAccess.contains("run_terminal_command"))
    }
}
