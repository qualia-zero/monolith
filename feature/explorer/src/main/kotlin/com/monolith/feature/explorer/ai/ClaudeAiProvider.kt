package com.monolith.feature.explorer.ai

import android.content.Context
import android.util.Base64
import com.monolith.core.model.AiProviderAccount
import com.monolith.core.model.AiProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

object ClaudeAiProvider : AiProvider {

    override val type: AiProviderType = AiProviderType.CLAUDE

    private const val ANTHROPIC_VERSION = "2023-06-01"
    private const val MAX_TOOL_ROUNDS = 6
    private const val DEFAULT_MAX_TOKENS = 8_192
    private const val TEXT_ATTACHMENT_MAX_CHARS = 32_000

    private val THINKING_LOW = ThinkingLevelOption("low", "Niedrig")
    private val THINKING_MEDIUM = ThinkingLevelOption("medium", "Mittel")
    private val THINKING_HIGH = ThinkingLevelOption("high", "Hoch")
    private val THINKING_XHIGH = ThinkingLevelOption("xhigh", "Sehr hoch")
    private val THINKING_MAX = ThinkingLevelOption("max", "Maximum")

    private val DATED_SNAPSHOT_REGEX = Regex("""-\d{8}(?:-|$)""")
    private val VERSION_PAIR_REGEX = Regex("""(?:^|-)(\d+)[.-](\d+)(?:-|$)""")
    private val VERSION_SINGLE_REGEX = Regex("""(?:^|-)(?:opus|sonnet|haiku)-(\d+)(?:-|$)|claude-(\d+)(?:-|$)""")

    private val modelsCache = ConcurrentHashMap<String, List<AiModelOption>>()

    private fun claudeCapabilities(
        thinkingLevels: List<ThinkingLevelOption> = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
        defaultThinkingLevelId: String = "",
        usesAdaptiveThinking: Boolean = false,
        maxOutputTokens: Int? = DEFAULT_MAX_TOKENS,
    ) = AiModelCapabilities(
        supportsTextOutput = true,
        supportsImageOutput = false,
        supportsImageInput = true,
        supportsDocumentInput = true,
        supportsAudioInput = false,
        supportsVideoInput = false,
        supportsFunctionCalling = true,
        supportsStreaming = true,
        supportsWebSearch = false,
        supportsUrlContext = false,
        supportsCodeExecution = false,
        supportedThinkingLevels = thinkingLevels,
        defaultThinkingLevelId = defaultThinkingLevelId,
        usesAdaptiveThinking = usesAdaptiveThinking,
        supportsServerSideHistory = false,
        maxTemperature = 1.0f,
        defaultTemperature = 1.0f,
        defaultOutputTokenLimit = maxOutputTokens,
    )

    private val FALLBACK_MODELS: List<AiModelOption> = listOf(
        AiModelOption(
            id = "claude-opus-4-6",
            label = "Claude Opus 4.6",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude",
            capabilities = claudeCapabilities(
                thinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH, THINKING_MAX),
                defaultThinkingLevelId = "high",
                usesAdaptiveThinking = true,
            ),
        ),
        AiModelOption(
            id = "claude-opus-4-5-20251101",
            label = "Claude Opus 4.5",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude",
            capabilities = claudeCapabilities(
                thinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
                defaultThinkingLevelId = "medium",
                usesAdaptiveThinking = false,
            ),
        ),
        AiModelOption(
            id = "claude-opus-4-20250514",
            label = "Claude Opus 4",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude",
            capabilities = claudeCapabilities(
                thinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
                defaultThinkingLevelId = "medium",
                usesAdaptiveThinking = false,
            ),
        ),
        AiModelOption(
            id = "claude-sonnet-4-6",
            label = "Claude Sonnet 4.6",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude",
            capabilities = claudeCapabilities(
                thinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH, THINKING_MAX),
                defaultThinkingLevelId = "high",
                usesAdaptiveThinking = true,
            ),
        ),
        AiModelOption(
            id = "claude-sonnet-4-5-20250929",
            label = "Claude Sonnet 4.5",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude",
            capabilities = claudeCapabilities(
                thinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
                defaultThinkingLevelId = "medium",
                usesAdaptiveThinking = false,
            ),
        ),
        AiModelOption(
            id = "claude-sonnet-4-20250514",
            label = "Claude Sonnet 4",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude",
            capabilities = claudeCapabilities(
                thinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
                defaultThinkingLevelId = "medium",
                usesAdaptiveThinking = false,
            ),
        ),
        AiModelOption(
            id = "claude-haiku-4-5-20251001",
            label = "Claude Haiku 4.5",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude",
            capabilities = claudeCapabilities(
                thinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
                defaultThinkingLevelId = "medium",
                usesAdaptiveThinking = false,
            ),
        ),
        AiModelOption(
            id = "claude-3-5-haiku-latest",
            label = "Claude 3.5 Haiku",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude",
            capabilities = claudeCapabilities(thinkingLevels = emptyList()),
        ),
    )

    override fun fallbackModels(): List<AiModelOption> = FALLBACK_MODELS

    internal fun classifyClaudeFolder(id: String): String = "Claude"

    internal fun claudeTierRank(id: String): Int {
        val lower = id.lowercase()
        return when {
            lower.contains("opus") -> 0
            lower.contains("sonnet") -> 1
            lower.contains("haiku") -> 2
            else -> 3
        }
    }

    internal fun claudeVersionRank(id: String): Int {
        val lower = id.lowercase()
        val pairMatch = VERSION_PAIR_REGEX.find(lower)
        if (pairMatch != null) {
            val major = pairMatch.groupValues[1].toIntOrNull() ?: 0
            val minor = pairMatch.groupValues[2].toIntOrNull() ?: 0
            // Ignore 8-digit dates like 20250514 if matched accidentally
            if (major < 100 && minor < 100) {
                return major * 100 + minor
            }
        }
        val singleMatch = VERSION_SINGLE_REGEX.find(lower)
        if (singleMatch != null) {
            val major = (singleMatch.groupValues[1].ifBlank { singleMatch.groupValues[2] }).toIntOrNull() ?: 0
            if (major < 100) return major * 100
        }
        return 0
    }

    internal fun inferCapabilities(modelId: String): AiModelCapabilities {
        val lower = modelId.lowercase()
        val rank = claudeVersionRank(lower)
        val maxTokens = when {
            rank >= 400 || rank == 307 -> 16_384
            else -> DEFAULT_MAX_TOKENS
        }
        return when {
            rank >= 406 -> claudeCapabilities(
                thinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH, THINKING_MAX),
                defaultThinkingLevelId = "high",
                usesAdaptiveThinking = true,
                maxOutputTokens = maxTokens,
            )
            rank >= 307 -> claudeCapabilities(
                thinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
                defaultThinkingLevelId = "medium",
                usesAdaptiveThinking = false,
                maxOutputTokens = maxTokens,
            )
            else -> claudeCapabilities(
                thinkingLevels = emptyList(),
                maxOutputTokens = maxTokens,
            )
        }
    }

    internal data class RawClaudeModelDescriptor(
        val id: String,
        val displayName: String = "",
        val maxTokens: Int? = null,
        val hasCapabilities: Boolean = false,
        val thinkingSupported: Boolean = false,
        val adaptiveThinkingSupported: Boolean = false,
        val effortSupported: Boolean = false,
        val supportedEffortLevels: List<String> = emptyList(),
    )

    internal fun resolveModelCapabilities(descriptor: RawClaudeModelDescriptor): AiModelCapabilities {
        if (!descriptor.hasCapabilities) {
            val inferred = inferCapabilities(descriptor.id)
            return if (descriptor.maxTokens != null) {
                inferred.copy(defaultOutputTokenLimit = descriptor.maxTokens)
            } else {
                inferred
            }
        }

        val levels = if (!descriptor.thinkingSupported && !descriptor.effortSupported) {
            emptyList()
        } else if (descriptor.effortSupported) {
            val allOptions = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH, THINKING_XHIGH, THINKING_MAX)
            allOptions.filter { it.id in descriptor.supportedEffortLevels }.ifEmpty {
                listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH)
            }
        } else {
            listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH)
        }

        val usesAdaptive = descriptor.adaptiveThinkingSupported || descriptor.effortSupported
        val defaultLevelId = when {
            levels.isEmpty() -> ""
            usesAdaptive && levels.any { it.id == "high" } -> "high"
            levels.any { it.id == "medium" } -> "medium"
            else -> levels.first().id
        }

        return claudeCapabilities(
            thinkingLevels = levels,
            defaultThinkingLevelId = defaultLevelId,
            usesAdaptiveThinking = usesAdaptive,
            maxOutputTokens = descriptor.maxTokens ?: inferCapabilities(descriptor.id).defaultOutputTokenLimit,
        )
    }

    internal fun formatClaudeDisplayName(id: String): String {
        val rawParts = id.trim().split('-').filter { it.isNotBlank() }
        if (rawParts.isEmpty()) return id
        val merged = mutableListOf<String>()
        var i = 0
        while (i < rawParts.size) {
            val cur = rawParts[i]
            val next = rawParts.getOrNull(i + 1)
            if (cur.all { it.isDigit() } && cur.length <= 2 &&
                next != null && next.all { it.isDigit() } && next.length <= 2
            ) {
                merged.add("$cur.$next")
                i += 2
            } else {
                merged.add(
                    cur.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase() else ch.toString()
                    },
                )
                i++
            }
        }
        return merged.joinToString(" ")
    }

    internal fun filterAndSortModels(descriptors: List<RawClaudeModelDescriptor>): List<AiModelOption> {
        val byId = LinkedHashMap<String, AiModelOption>()
        for (item in descriptors) {
            val id = item.id.trim()
            if (id.isBlank()) continue
            val rawDisplay = item.displayName.trim()
            val label = if (rawDisplay.isNotBlank() && !rawDisplay.contains('-')) {
                rawDisplay
            } else {
                formatClaudeDisplayName(id)
            }
            val folder = classifyClaudeFolder(id)
            byId.putIfAbsent(
                id,
                AiModelOption(
                    id = id,
                    label = label,
                    providerType = AiProviderType.CLAUDE,
                    family = AiModelFamily.CLAUDE,
                    folder = folder,
                    capabilities = resolveModelCapabilities(item),
                ),
            )
        }
        return byId.values.sortedWith(
            compareByDescending<AiModelOption> { claudeVersionRank(it.id) }
                .thenBy { claudeTierRank(it.id) }
                .thenBy { if (DATED_SNAPSHOT_REGEX.containsMatchIn(it.id.lowercase())) 1 else 0 }
                .thenBy { it.label.lowercase() },
        )
    }

    internal fun parseModelsResponse(pages: List<String>): List<AiModelOption> {
        val descriptors = buildList {
            for (rawPage in pages) {
                val data = runCatching { JSONObject(rawPage).optJSONArray("data") }.getOrNull() ?: continue
                for (i in 0 until data.length()) {
                    val obj = data.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isBlank()) continue
                    val capsObj = obj.optJSONObject("capabilities")
                    val thinkingObj = capsObj?.optJSONObject("thinking")
                    val typesObj = thinkingObj?.optJSONObject("types")
                    val effortObj = capsObj?.optJSONObject("effort")
                    val supportedEfforts = if (effortObj != null) {
                        listOf("low", "medium", "high", "xhigh", "max").filter { key ->
                            effortObj.optJSONObject(key)?.optBoolean("supported", false) == true
                        }
                    } else {
                        emptyList()
                    }
                    add(
                        RawClaudeModelDescriptor(
                            id = id,
                            displayName = obj.optString("display_name").trim(),
                            maxTokens = obj.optInt("max_tokens", 0).takeIf { it > 0 },
                            hasCapabilities = capsObj != null,
                            thinkingSupported = thinkingObj?.optBoolean("supported", false) ?: false,
                            adaptiveThinkingSupported = typesObj?.optJSONObject("adaptive")?.optBoolean("supported", false) ?: false,
                            effortSupported = effortObj?.optBoolean("supported", false) ?: false,
                            supportedEffortLevels = supportedEfforts,
                        ),
                    )
                }
            }
        }
        return filterAndSortModels(descriptors)
    }

    override fun getCachedModels(account: AiProviderAccount): List<AiModelOption>? {
        if (account.apiKey.isBlank()) return null
        return modelsCache["${account.resolvedBaseUrl}|${account.apiKey.trim()}"]?.takeIf { it.isNotEmpty() }
    }

    override suspend fun fetchModels(
        account: AiProviderAccount,
        forceRefresh: Boolean,
    ): Result<List<AiModelOption>> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = account.apiKey.trim()
            require(apiKey.isNotEmpty()) { "Claude-API-Key fehlt." }
            val baseUrl = account.resolvedBaseUrl
            val cacheKey = "$baseUrl|$apiKey"

            if (!forceRefresh) {
                modelsCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@runCatching it }
            }

            val pages = mutableListOf<String>()
            var afterId: String? = null
            var pageCount = 0

            do {
                pageCount++
                val urlStr = buildString {
                    append("$baseUrl/models?limit=100")
                    if (!afterId.isNullOrBlank()) {
                        append("&after_id=")
                        append(URLEncoder.encode(afterId, "UTF-8"))
                    }
                }
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("x-api-key", apiKey)
                    setRequestProperty("anthropic-version", ANTHROPIC_VERSION)
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        val errBody = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                        val msg = runCatching {
                            JSONObject(errBody).optJSONObject("error")?.optString("message")
                        }.getOrNull()?.takeIf { it.isNotBlank() }
                        throw IllegalStateException(msg ?: "Claude-Modelle konnten nicht geladen werden ($code).")
                    }
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    pages.add(body)
                    val root = runCatching { JSONObject(body) }.getOrNull()
                    val hasMore = root?.optBoolean("has_more", false) == true
                    afterId = if (hasMore) root?.optString("last_id")?.takeIf { it.isNotBlank() } else null
                } finally {
                    conn.disconnect()
                }
            } while (!afterId.isNullOrBlank() && pageCount < 5)

            val parsed = parseModelsResponse(pages)
            if (parsed.isEmpty()) {
                throw IllegalStateException("Keine Claude-Modelle gefunden.")
            }
            modelsCache[cacheKey] = parsed
            parsed
        }
    }

    private sealed class StreamBlock(val index: Int) {
        class Thinking(index: Int) : StreamBlock(index) {
            val text = StringBuilder()
            val signature = StringBuilder()
        }

        class RedactedThinking(index: Int, val data: String) : StreamBlock(index)

        class Text(index: Int) : StreamBlock(index) {
            val text = StringBuilder()
        }

        class ToolUse(index: Int, val id: String, val name: String) : StreamBlock(index) {
            val inputBuffer = StringBuilder()
        }
    }

    internal data class ResolvedClaudeRequestParams(
        val maxTokens: Int,
        val thinkingActive: Boolean,
        val usesAdaptive: Boolean,
        val effortId: String?,
        val budgetTokens: Int?,
        val temperature: Double?,
        val topP: Double?,
    )

    internal fun resolveRequestParams(request: AiChatRequest): ResolvedClaudeRequestParams {
        val settings = request.settings
        val caps = request.model.capabilities
        val configuredMax = settings.maxOutputTokens?.takeIf { it > 0 }
            ?: caps.defaultOutputTokenLimit
            ?: DEFAULT_MAX_TOKENS

        val requestedThinking = settings.thinkingLevel.trim()
        val activeThinkingId = when {
            caps.supportedThinkingLevels.isEmpty() -> ""
            requestedThinking.isNotEmpty() && caps.supportedThinkingLevels.any { it.id == requestedThinking } ->
                requestedThinking
            else -> caps.defaultThinkingLevelId.takeIf { id ->
                id.isNotEmpty() && caps.supportedThinkingLevels.any { it.id == id }
            }.orEmpty()
        }

        val thinkingActive = activeThinkingId.isNotEmpty()
        val effectiveMaxTokens = if (thinkingActive && !caps.usesAdaptiveThinking && configuredMax <= 1024) {
            2048
        } else {
            configuredMax
        }

        val effortId = if (thinkingActive && caps.usesAdaptiveThinking) activeThinkingId else null
        val budgetTokens = if (thinkingActive && !caps.usesAdaptiveThinking) {
            when (activeThinkingId) {
                "minimal", "low" -> 1024
                "high", "xhigh", "max" -> 8192
                else -> 4096
            }.coerceAtMost((effectiveMaxTokens - 256).coerceAtLeast(1024))
        } else {
            null
        }

        // Anthropic API forbids top_p and non-1.0 temperature while thinking is enabled,
        // and newer Claude models reject specifying both temperature and top_p together.
        val temp = if (!thinkingActive) settings.temperature?.coerceIn(0f, 1f)?.toDouble() else null
        val topP = if (!thinkingActive && temp == null) settings.topP?.coerceIn(0f, 1f)?.toDouble() else null

        return ResolvedClaudeRequestParams(
            maxTokens = effectiveMaxTokens,
            thinkingActive = thinkingActive,
            usesAdaptive = caps.usesAdaptiveThinking,
            effortId = effortId,
            budgetTokens = budgetTokens,
            temperature = temp,
            topP = topP,
        )
    }

    internal fun buildMessageRequestBody(
        request: AiChatRequest,
        systemPrompt: String?,
        toolsArray: JSONArray,
        messagesArray: JSONArray,
    ): JSONObject {
        val params = resolveRequestParams(request)

        return JSONObject().apply {
            put("model", request.model.id)
            put("max_tokens", params.maxTokens)
            put("stream", true)
            if (systemPrompt != null) {
                put("system", systemPrompt)
            }
            if (toolsArray.length() > 0) {
                put("tools", toolsArray)
            }

            if (params.thinkingActive) {
                if (params.usesAdaptive && params.effortId != null) {
                    put(
                        "thinking",
                        JSONObject().apply {
                            put("type", "adaptive")
                        },
                    )
                    put(
                        "output_config",
                        JSONObject().apply {
                            put("effort", params.effortId)
                        },
                    )
                } else if (params.budgetTokens != null) {
                    put(
                        "thinking",
                        JSONObject().apply {
                            put("type", "enabled")
                            put("budget_tokens", params.budgetTokens)
                        },
                    )
                }
            } else {
                params.temperature?.let { put("temperature", it) }
                params.topP?.let { put("top_p", it) }
            }

            put("messages", messagesArray)
        }
    }

    override suspend fun sendMessage(
        context: Context,
        account: AiProviderAccount,
        request: AiChatRequest,
        callbacks: AiStreamCallbacks,
    ): Result<AiTurnOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = account.apiKey.trim()
            require(apiKey.isNotEmpty()) { "Claude-API-Key fehlt." }
            val baseUrl = account.resolvedBaseUrl
            val settings = request.settings
            val caps = request.model.capabilities

            val systemPrompt = AiPromptBuilder.buildSystemPrompt(
                instructions = settings.instructions,
                currentDirectory = request.currentDirectory,
                readToolsEnabled = settings.readToolsEnabled && caps.supportsFunctionCalling,
                writeToolsEnabled = settings.writeToolsEnabled,
                terminalEnabled = settings.terminalEnabled,
            )

            val toolsArray = if (settings.readToolsEnabled && caps.supportsFunctionCalling) {
                ExplorerAiTools.toolDeclarationsAnthropicJson(
                    readToolsEnabled = true,
                    writeToolsEnabled = settings.writeToolsEnabled,
                    terminalEnabled = settings.terminalEnabled,
                )
            } else {
                JSONArray()
            }

            val messagesArray = JSONArray()
            for (hist in request.history) {
                val role = if (hist.isUser) "user" else "assistant"
                val blocks = buildContentBlocks(hist.text, hist.attachments)
                appendNormalizedMessage(messagesArray, role, blocks)
            }
            appendNormalizedMessage(
                messagesArray,
                "user",
                buildContentBlocks(request.userText, request.attachments),
            )

            var round = 0
            while (round < MAX_TOOL_ROUNDS && currentCoroutineContext().isActive) {
                round++
                val body = buildMessageRequestBody(
                    request = request,
                    systemPrompt = systemPrompt,
                    toolsArray = toolsArray,
                    messagesArray = messagesArray,
                )

                val (assistantBlocks, toolUses) = executeStreamingTurn(baseUrl, apiKey, body, callbacks)
                if (toolUses.isEmpty()) {
                    callbacks.onToolStatus(null)
                    return@runCatching AiTurnOutput()
                }

                messagesArray.put(
                    JSONObject().apply {
                        put("role", "assistant")
                        put("content", assistantBlocks)
                    },
                )

                val toolResultBlocks = JSONArray()
                for (toolUse in toolUses) {
                    callbacks.onToolStatus("Tool: ${toolUse.name}…")
                    val argsJson = runCatching {
                        JSONObject(toolUse.inputBuffer.toString().ifBlank { "{}" })
                    }.getOrElse { JSONObject() }

                    val outputText = ExplorerAiTools.execute(
                        name = toolUse.name,
                        arguments = argsJson,
                        currentDirectory = request.currentDirectory,
                        readToolsEnabled = settings.readToolsEnabled,
                        writeToolsEnabled = settings.writeToolsEnabled,
                        terminalEnabled = settings.terminalEnabled,
                    )

                    callbacks.onToolCallTrace(
                        ToolCallTrace(
                            name = toolUse.name,
                            arguments = argsJson.toString(),
                            resultPreview = outputText.take(260),
                        ),
                    )

                    toolResultBlocks.put(
                        JSONObject().apply {
                            put("type", "tool_result")
                            put("tool_use_id", toolUse.id)
                            put("content", outputText)
                        },
                    )
                }

                messagesArray.put(
                    JSONObject().apply {
                        put("role", "user")
                        put("content", toolResultBlocks)
                    },
                )
                callbacks.onToolStatus(null)
            }

            callbacks.onToolStatus(null)
            AiTurnOutput()
        }
    }

    private fun appendNormalizedMessage(
        messagesArray: JSONArray,
        role: String,
        blocks: JSONArray,
    ) {
        if (blocks.length() == 0) return
        val lastIdx = messagesArray.length() - 1
        if (lastIdx >= 0) {
            val prev = messagesArray.optJSONObject(lastIdx)
            if (prev != null && prev.optString("role") == role) {
                val prevContent = prev.optJSONArray("content")
                if (prevContent != null) {
                    for (i in 0 until blocks.length()) {
                        prevContent.put(blocks.get(i))
                    }
                    return
                }
            }
        }
        messagesArray.put(
            JSONObject().apply {
                put("role", role)
                put("content", blocks)
            },
        )
    }

    private fun buildContentBlocks(
        text: String,
        attachments: List<AiAttachment>,
    ): JSONArray {
        val blocks = JSONArray()
        for (att in attachments) {
            val file = File(att.localPath)
            if (!file.exists() || !file.isFile) continue
            when (att.kind) {
                AiAttachmentKind.IMAGE -> {
                    val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                    blocks.put(
                        JSONObject().apply {
                            put("type", "image")
                            put(
                                "source",
                                JSONObject().apply {
                                    put("type", "base64")
                                    put("media_type", att.mimeType)
                                    put("data", b64)
                                },
                            )
                        },
                    )
                }
                AiAttachmentKind.DOCUMENT -> {
                    if (att.mimeType.equals("application/pdf", ignoreCase = true)) {
                        val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                        blocks.put(
                            JSONObject().apply {
                                put("type", "document")
                                put(
                                    "source",
                                    JSONObject().apply {
                                        put("type", "base64")
                                        put("media_type", "application/pdf")
                                        put("data", b64)
                                    },
                                )
                            },
                        )
                    }
                }
                AiAttachmentKind.TEXT_FILE -> {
                    val content = runCatching {
                        file.bufferedReader(Charsets.UTF_8).use { reader ->
                            val buf = CharArray(TEXT_ATTACHMENT_MAX_CHARS)
                            val read = reader.read(buf)
                            if (read <= 0) "" else String(buf, 0, read)
                        }
                    }.getOrDefault("")
                    blocks.put(
                        JSONObject().apply {
                            put("type", "text")
                            put("text", "[Datei: ${att.fileName}]\n$content")
                        },
                    )
                }
                AiAttachmentKind.AUDIO, AiAttachmentKind.VIDEO -> Unit
            }
        }
        if (text.isNotBlank() || blocks.length() == 0) {
            blocks.put(
                JSONObject().apply {
                    put("type", "text")
                    put("text", text.ifBlank { "Analysiere den Anhang." })
                },
            )
        }
        return blocks
    }

    private suspend fun executeStreamingTurn(
        baseUrl: String,
        apiKey: String,
        body: JSONObject,
        callbacks: AiStreamCallbacks,
    ): Pair<JSONArray, List<StreamBlock.ToolUse>> {
        val conn = (URL("$baseUrl/messages").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 120_000
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("x-api-key", apiKey)
            setRequestProperty("anthropic-version", ANTHROPIC_VERSION)
        }

        try {
            conn.outputStream.use { os ->
                os.write(body.toString().toByteArray(Charsets.UTF_8))
                os.flush()
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val msg = runCatching {
                    JSONObject(errBody).optJSONObject("error")?.optString("message")
                }.getOrNull()?.takeIf { it.isNotBlank() }
                throw IllegalStateException(msg ?: "Claude-API-Fehler ($code).")
            }

            val blocksByIndex = mutableMapOf<Int, StreamBlock>()

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val dataBuffer = StringBuilder()
                while (currentCoroutineContext().isActive) {
                    val line = reader.readLine() ?: break
                    if (line.startsWith("data:")) {
                        val payload = line.removePrefix("data:").trimStart()
                        if (payload == "[DONE]") continue
                        dataBuffer.append(payload)
                    } else if (line.isBlank() && dataBuffer.isNotEmpty()) {
                        val rawJson = dataBuffer.toString()
                        dataBuffer.setLength(0)
                        val eventObj = runCatching { JSONObject(rawJson) }.getOrNull() ?: continue
                        when (eventObj.optString("type")) {
                            "content_block_start" -> {
                                val index = eventObj.optInt("index", -1)
                                val block = eventObj.optJSONObject("content_block") ?: continue
                                if (index < 0) continue
                                when (block.optString("type")) {
                                    "thinking" -> {
                                        blocksByIndex[index] = StreamBlock.Thinking(index).apply {
                                            val initial = block.optString("thinking")
                                            if (initial.isNotEmpty()) {
                                                text.append(initial)
                                                callbacks.onThoughtDelta(initial)
                                            }
                                            val sig = block.optString("signature")
                                            if (sig.isNotEmpty()) signature.append(sig)
                                        }
                                    }
                                    "redacted_thinking" -> {
                                        val data = block.optString("data")
                                        if (data.isNotEmpty()) {
                                            blocksByIndex[index] = StreamBlock.RedactedThinking(index, data)
                                        }
                                    }
                                    "text" -> {
                                        blocksByIndex[index] = StreamBlock.Text(index).apply {
                                            val initial = block.optString("text")
                                            if (initial.isNotEmpty()) {
                                                text.append(initial)
                                                callbacks.onTextDelta(initial)
                                            }
                                        }
                                    }
                                    "tool_use" -> {
                                        val id = block.optString("id")
                                        val name = block.optString("name")
                                        if (id.isNotBlank() && name.isNotBlank()) {
                                            blocksByIndex[index] = StreamBlock.ToolUse(index, id, name)
                                        }
                                    }
                                }
                            }
                            "content_block_delta" -> {
                                val index = eventObj.optInt("index", -1)
                                val delta = eventObj.optJSONObject("delta") ?: continue
                                when (delta.optString("type")) {
                                    "text_delta" -> {
                                        val t = delta.optString("text")
                                        if (t.isNotEmpty()) {
                                            val block = blocksByIndex.getOrPut(index) { StreamBlock.Text(index) }
                                            if (block is StreamBlock.Text) block.text.append(t)
                                            callbacks.onTextDelta(t)
                                        }
                                    }
                                    "thinking_delta" -> {
                                        val t = delta.optString("thinking")
                                        if (t.isNotEmpty()) {
                                            val block = blocksByIndex.getOrPut(index) { StreamBlock.Thinking(index) }
                                            if (block is StreamBlock.Thinking) block.text.append(t)
                                            callbacks.onThoughtDelta(t)
                                        }
                                    }
                                    "signature_delta" -> {
                                        val sig = delta.optString("signature")
                                        if (sig.isNotEmpty()) {
                                            (blocksByIndex[index] as? StreamBlock.Thinking)?.signature?.append(sig)
                                        }
                                    }
                                    "input_json_delta" -> {
                                        val partial = delta.optString("partial_json")
                                        if (partial.isNotEmpty()) {
                                            (blocksByIndex[index] as? StreamBlock.ToolUse)?.inputBuffer?.append(partial)
                                        }
                                    }
                                }
                            }
                            "error" -> {
                                val errMsg = eventObj.optJSONObject("error")?.optString("message")
                                    ?: "Claude-Streaming-Fehler."
                                throw IllegalStateException(errMsg)
                            }
                        }
                    }
                }
            }

            val orderedBlocks = blocksByIndex.entries.sortedBy { it.key }.map { it.value }
            val orderedTools = orderedBlocks.filterIsInstance<StreamBlock.ToolUse>()
            val assistantBlocks = JSONArray().apply {
                for (blk in orderedBlocks) {
                    when (blk) {
                        is StreamBlock.Thinking -> {
                            put(
                                JSONObject().apply {
                                    put("type", "thinking")
                                    put("thinking", blk.text.toString())
                                    if (blk.signature.isNotEmpty()) {
                                        put("signature", blk.signature.toString())
                                    }
                                },
                            )
                        }
                        is StreamBlock.RedactedThinking -> {
                            put(
                                JSONObject().apply {
                                    put("type", "redacted_thinking")
                                    put("data", blk.data)
                                },
                            )
                        }
                        is StreamBlock.Text -> {
                            if (blk.text.isNotEmpty()) {
                                put(
                                    JSONObject().apply {
                                        put("type", "text")
                                        put("text", blk.text.toString())
                                    },
                                )
                            }
                        }
                        is StreamBlock.ToolUse -> {
                            val inputObj = runCatching {
                                JSONObject(blk.inputBuffer.toString().ifBlank { "{}" })
                            }.getOrElse { JSONObject() }
                            put(
                                JSONObject().apply {
                                    put("type", "tool_use")
                                    put("id", blk.id)
                                    put("name", blk.name)
                                    put("input", inputObj)
                                },
                            )
                        }
                    }
                }
            }

            return assistantBlocks to orderedTools
        } finally {
            conn.disconnect()
        }
    }
}
