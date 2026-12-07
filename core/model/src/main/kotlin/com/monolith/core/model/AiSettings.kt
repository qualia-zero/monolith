package com.monolith.core.model

enum class AiProviderType(
    val label: String,
    val defaultBaseUrl: String,
    val keyPlaceholder: String,
) {
    GEMINI(
        label = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        keyPlaceholder = "AIza…",
    ),
    CLAUDE(
        label = "Anthropic Claude",
        defaultBaseUrl = "https://api.anthropic.com/v1",
        keyPlaceholder = "sk-ant-…",
    ),
    OPENAI_COMPATIBLE(
        label = "OpenAI-kompatibel",
        defaultBaseUrl = "https://api.venice.ai/api/v1",
        keyPlaceholder = "sk-…",
    ),
}

data class AiProviderAccount(
    val id: String,
    val providerType: AiProviderType,
    val label: String,
    val apiKey: String,
    val baseUrl: String = "",
) {
    val resolvedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/').ifBlank { providerType.defaultBaseUrl }
}

data class AiSettings(
    val accounts: List<AiProviderAccount> = emptyList(),
    val activeAccountId: String? = null,
    val modelId: String = "",
    val thinkingLevel: String = "",
    val instructions: String = "",
    val readToolsEnabled: Boolean = false,
    val writeToolsEnabled: Boolean = false,
    val terminalEnabled: Boolean = false,
    val webSearchEnabled: Boolean = false,
    val imageSearchEnabled: Boolean = false,
    val urlContextEnabled: Boolean = false,
    val codeExecutionEnabled: Boolean = false,
    val imageAspectRatio: String = "",
    val imageSize: String = "",
    val imageIncludeText: Boolean = true,
    val temperature: Float? = null,
    val topP: Float? = null,
    val maxOutputTokens: Int? = null,
    val serverSideHistory: Boolean = true,
) {
    val activeAccount: AiProviderAccount?
        get() = accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()
}
