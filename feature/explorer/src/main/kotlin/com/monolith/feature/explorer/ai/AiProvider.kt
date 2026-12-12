package com.monolith.feature.explorer.ai

import android.content.Context
import com.monolith.core.model.AiProviderAccount
import com.monolith.core.model.AiProviderType
import com.monolith.core.model.AiSettings
import java.io.File

enum class AiModelFamily(val label: String) {
    GEMINI("Gemini"),
    GEMMA("Gemma"),
    NANO_BANANA("Nano Banana"),
    AUDIO_SPEECH("Audio & Sprache"),
    CLAUDE("Claude"),
    CHAT("Chat"),
    IMAGE("Bildgenerierung"),
    OTHER("Sonstige"),
}

data class ThinkingLevelOption(
    val id: String,
    val label: String,
)

data class AiModelCapabilities(
    val supportsTextOutput: Boolean = true,
    val supportsImageOutput: Boolean = false,
    val supportsImageInput: Boolean = false,
    val supportsDocumentInput: Boolean = false,
    val supportsAudioInput: Boolean = false,
    val supportsVideoInput: Boolean = false,
    val supportsFunctionCalling: Boolean = false,
    val supportsStreaming: Boolean = true,
    val supportsWebSearch: Boolean = false,
    val supportsImageSearch: Boolean = false,
    val supportsUrlContext: Boolean = false,
    val supportsCodeExecution: Boolean = false,
    val supportedThinkingLevels: List<ThinkingLevelOption> = emptyList(),
    val defaultThinkingLevelId: String = "",
    val usesAdaptiveThinking: Boolean = false,
    val supportedAspectRatios: List<String> = emptyList(),
    val supportedImageSizes: List<String> = emptyList(),
    val supportsServerSideHistory: Boolean = false,
    val maxTemperature: Float = 2.0f,
    val defaultTemperature: Float? = null,
    val defaultTopP: Float? = null,
    val defaultOutputTokenLimit: Int? = null,
) {
    val supportsAnyMediaInput: Boolean
        get() = supportsImageInput || supportsDocumentInput || supportsAudioInput || supportsVideoInput

    val defaultThinkingLevel: ThinkingLevelOption?
        get() = supportedThinkingLevels.firstOrNull { it.id == defaultThinkingLevelId }
            ?: supportedThinkingLevels.firstOrNull { it.id == "medium" }
            ?: supportedThinkingLevels.firstOrNull()
}

data class AiModelOption(
    val id: String,
    val label: String,
    val providerType: AiProviderType,
    val description: String = "",
    val family: AiModelFamily = AiModelFamily.CHAT,
    val folder: String = family.label,
    val capabilities: AiModelCapabilities = AiModelCapabilities(),
)

enum class AiAttachmentKind {
    IMAGE,
    DOCUMENT,
    AUDIO,
    VIDEO,
    TEXT_FILE,
}

data class AiAttachment(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val kind: AiAttachmentKind,
    val localPath: String,
    val sizeBytes: Long,
)

data class AiGeneratedMedia(
    val id: String,
    val mimeType: String,
    val localPath: String,
    val fileName: String,
)

data class ToolCallTrace(
    val name: String,
    val arguments: String,
    val resultPreview: String,
)

data class AiHistoryMessage(
    val isUser: Boolean,
    val text: String,
    val attachments: List<AiAttachment> = emptyList(),
)

data class AiChatRequest(
    val model: AiModelOption,
    val userText: String,
    val attachments: List<AiAttachment>,
    val history: List<AiHistoryMessage>,
    val previousInteractionId: String?,
    val currentDirectory: String,
    val settings: AiSettings,
)

data class AiStreamCallbacks(
    val onTextDelta: (String) -> Unit,
    val onThoughtDelta: (String) -> Unit = {},
    val onImageGenerated: (AiGeneratedMedia) -> Unit = {},
    val onToolCallTrace: (ToolCallTrace) -> Unit = {},
    val onToolStatus: (String?) -> Unit = {},
)

data class AiTurnOutput(
    val interactionId: String? = null,
)

object AiPromptBuilder {
    const val CURRENT_DIR_PLACEHOLDER = "{current_dir}"

    fun buildEnvironmentPrompt(
        currentDirectory: String,
        readToolsEnabled: Boolean,
        writeToolsEnabled: Boolean,
        terminalEnabled: Boolean,
    ): String {
        if (!readToolsEnabled) return ""
        val resolvedDir = currentDirectory.ifBlank { "/storage/emulated/0" }
        return buildString {
            appendLine("Aktueller Ordner: $resolvedDir (relative Pfade erlaubt, Unterordner über `<ordner>/<name>`).")
            appendLine("Dateisystem-Tools bei Bedarf per Funktionsaufruf nutzen:")
            appendLine("- Lesen: `list_directory(path, include_hidden)`, `read_text_file(path, max_chars)`, `get_file_info(path)`, `search_files(query, directory)`, `list_archive_contents(path, password)`")
            if (writeToolsEnabled) {
                appendLine("- Schreiben (nur auf ausdrücklichen Wunsch): `write_text_file(path, content, append)`, `edit_text_file(path, old_text, new_text, replace_all)`, `create_directory(path)`, `move_or_rename_path(source_path, destination_path)`, `delete_path(path, recursive)`")
            }
            if (writeToolsEnabled && terminalEnabled) {
                appendLine("- Terminal (`/system/bin/sh`): `run_terminal_command(command, working_dir, timeout_sec)`")
            }
        }.trimEnd()
    }

    /**
     * Returns `null` when file-system read access is disabled and the user left instructions empty,
     * enabling pure unprompted chat without any hidden system prompt.
     */
    fun buildSystemPrompt(
        instructions: String,
        currentDirectory: String,
        readToolsEnabled: Boolean,
        writeToolsEnabled: Boolean,
        terminalEnabled: Boolean,
    ): String? {
        val trimmedInstructions = instructions.trim()
        if (!readToolsEnabled) {
            return trimmedInstructions.ifEmpty { null }
        }
        val envPrompt = buildEnvironmentPrompt(
            currentDirectory = currentDirectory,
            readToolsEnabled = true,
            writeToolsEnabled = writeToolsEnabled,
            terminalEnabled = terminalEnabled,
        )
        return if (trimmedInstructions.isEmpty()) {
            envPrompt
        } else {
            "$trimmedInstructions\n\n$envPrompt"
        }
    }
}

interface AiProvider {
    val type: AiProviderType

    fun fallbackModels(): List<AiModelOption>

    fun getCachedModels(account: AiProviderAccount): List<AiModelOption>?

    suspend fun fetchModels(
        account: AiProviderAccount,
        forceRefresh: Boolean = false,
    ): Result<List<AiModelOption>>

    suspend fun sendMessage(
        context: Context,
        account: AiProviderAccount,
        request: AiChatRequest,
        callbacks: AiStreamCallbacks,
    ): Result<AiTurnOutput>
}

object AiProviderRegistry {
    fun forType(type: AiProviderType): AiProvider = when (type) {
        AiProviderType.GEMINI -> GeminiAiProvider
        AiProviderType.CLAUDE -> ClaudeAiProvider
        AiProviderType.OPENAI_COMPATIBLE -> OpenAiCompatibleAiProvider
    }
}

internal fun saveGeneratedImageBytes(
    context: Context,
    bytes: ByteArray,
    mimeType: String,
    index: Int,
): AiGeneratedMedia {
    val dir = File(context.cacheDir, "ai_generated").apply { mkdirs() }
    val ext = when {
        mimeType.contains("jpeg") || mimeType.contains("jpg") -> "jpg"
        mimeType.contains("webp") -> "webp"
        else -> "png"
    }
    val fileName = "monolith_ai_${System.currentTimeMillis()}_$index.$ext"
    val target = File(dir, fileName)
    target.writeBytes(bytes)
    return AiGeneratedMedia(
        id = "${System.currentTimeMillis()}_$index",
        mimeType = mimeType.ifBlank { "image/png" },
        localPath = target.absolutePath,
        fileName = fileName,
    )
}
