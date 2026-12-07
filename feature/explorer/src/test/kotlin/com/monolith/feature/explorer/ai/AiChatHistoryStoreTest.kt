package com.monolith.feature.explorer.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class AiChatHistoryStoreTest {

    @Test
    fun `thinking steps preserve chronological order of thoughts and tool calls`() {
        val steps = mutableListOf<ThinkingStep>()

        fun appendThought(delta: String) {
            val last = steps.lastOrNull()
            if (last != null && last.type == ThinkingStepType.THOUGHT) {
                steps[steps.lastIndex] = last.copy(text = last.text + delta)
            } else {
                steps.add(ThinkingStep(type = ThinkingStepType.THOUGHT, text = delta))
            }
        }

        fun appendTool(name: String, args: String, preview: String) {
            steps.add(
                ThinkingStep(
                    type = ThinkingStepType.TOOL_CALL,
                    toolName = name,
                    toolArguments = args,
                    toolResultPreview = preview,
                ),
            )
        }

        appendThought("Ich schaue ")
        appendThought("im Ordner nach.")
        appendTool("list_directory", "{\"path\":\"/storage/emulated/0\"}", "{\"entries\":[\"Download\"]}")
        appendThought("Alles gefunden.")

        assertEquals(3, steps.size)
        assertEquals(ThinkingStepType.THOUGHT, steps[0].type)
        assertEquals("Ich schaue im Ordner nach.", steps[0].text)
        assertEquals(ThinkingStepType.TOOL_CALL, steps[1].type)
        assertEquals("list_directory", steps[1].toolName)
        assertEquals(ThinkingStepType.THOUGHT, steps[2].type)
        assertEquals("Alles gefunden.", steps[2].text)
    }

    @Test
    fun `chat session stores model and thinking labels per message`() {
        val session = AiChatSession(
            id = "sess-1",
            title = "Test-Chat",
            updatedAtMs = 1_700_000_000_000L,
            previousInteractionId = "int-42",
            messages = listOf(
                AiChatMessage(id = 1L, role = ChatRole.USER, text = "Hallo"),
                AiChatMessage(
                    id = 2L,
                    role = ChatRole.ASSISTANT,
                    text = "Hi!",
                    modelLabel = "Gemini 4 Hydrogen",
                    thinkingLabel = "Hoch",
                ),
            ),
        )

        assertEquals("Gemini 4 Hydrogen", session.messages[1].modelLabel)
        assertEquals("Hoch", session.messages[1].thinkingLabel)
        assertEquals("int-42", session.previousInteractionId)
    }
}
