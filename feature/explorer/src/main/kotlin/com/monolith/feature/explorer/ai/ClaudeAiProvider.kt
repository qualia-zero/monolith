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
import java.util.concurrent.ConcurrentHashMap

object ClaudeAiProvider : AiProvider {

    override val type: AiProviderType = AiProviderType.CLAUDE

    private const val ANTHROPIC_VERSION = "2023-06-01"
    private const val MAX_TOOL_ROUNDS = 6
    private const val DEFAULT_MAX_TOKENS = 8_192
    private const val TEXT_ATTACHMENT_MAX_CHARS = 32_000

    private val modelsCache = ConcurrentHashMap<String, List<AiModelOption>>()

    private fun claudeCapabilities(supportsThinking: Boolean = true) = AiModelCapabilities(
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
        supportedThinkingLevels = if (supportsThinking) {
            listOf(
                ThinkingLevelOption("low", "Niedrig"),
                ThinkingLevelOption("medium", "Mittel"),
                ThinkingLevelOption("high", "Hoch"),
            )
        } else {
            emptyList()
        },
        supportsServerSideHistory = false,
        maxTemperature = 1.0f,
        defaultOutputTokenLimit = DEFAULT_MAX_TOKENS,
    )

    private val FALLBACK_MODELS = listOf(
        AiModelOption(
            id = "claude-sonnet-4-20250514",
            label = "Claude Sonnet 4",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude Sonnet",
            capabilities = claudeCapabilities(true),
        ),
        AiModelOption(
            id = "claude-opus-4-20250514",
            label = "Claude Opus 4",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude Opus",
            capabilities = claudeCapabilities(true),
        ),
        AiModelOption(
            id = "claude-3-7-sonnet-latest",
            label = "Claude 3.7 Sonnet",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude Sonnet",
            capabilities = claudeCapabilities(true),
        ),
        AiModelOption(
            id = "claude-3-5-haiku-latest",
            label = "Claude 3.5 Haiku",
            providerType = AiProviderType.CLAUDE,
            family = AiModelFamily.CLAUDE,
            folder = "Claude Haiku",
            capabilities = claudeCapabilities(false),
        ),
    )

    override fun fallbackModels(): List<AiModelOption> = FALLBACK_MODELS

    internal fun classifyClaudeFolder(id: String): String {
        val lower = id.lowercase()
        return when {
            lower.contains("opus") -> "Claude Opus"
            lower.contains("sonnet") -> "Claude Sonnet"
            lower.contains("haiku") -> "Claude Haiku"
            else -> "Claude"
        }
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

            val conn = (URL("$baseUrl/models?limit=100").openConnection() as HttpURLConnection).apply {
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
                val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
                val parsed = buildList {
                    for (i in 0 until data.length()) {
                        val obj = data.optJSONObject(i) ?: continue
                        val id = obj.optString("id").trim()
                        if (id.isBlank()) continue
                        val label = obj.optString("display_name").trim().ifBlank { id }
                        val supportsThinking = !id.contains("haiku-3") && !id.contains("3-5-haiku")
                        add(
                            AiModelOption(
                                id = id,
                                label = label,
                                providerType = AiProviderType.CLAUDE,
                                family = AiModelFamily.CLAUDE,
                                folder = classifyClaudeFolder(id),
                                capabilities = claudeCapabilities(supportsThinking),
                            ),
                        )
                    }
                }.sortedWith(compareBy<AiModelOption> { it.folder }.thenBy { it.label.lowercase() })
                if (parsed.isEmpty()) {
                    throw IllegalStateException("Keine Claude-Modelle gefunden.")
                }
                modelsCache[cacheKey] = parsed
                parsed
            } finally {
                conn.disconnect()
            }
        }
    }

    private data class PendingToolUse(
        val id: String,
        val name: String,
        val inputBuffer: StringBuilder = StringBuilder(),
    )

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
                messagesArray.put(
                    JSONObject().apply {
                        put("role", if (hist.isUser) "user" else "assistant")
                        put("content", buildContentBlocks(hist.text, hist.attachments))
                    },
                )
            }
            messagesArray.put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", buildContentBlocks(request.userText, request.attachments))
                },
            )

            var round = 0
            while (round < MAX_TOOL_ROUNDS && currentCoroutineContext().isActive) {
                round++
                val maxTokens = settings.maxOutputTokens?.takeIf { it > 0 } ?: DEFAULT_MAX_TOKENS
                val body = JSONObject().apply {
                    put("model", request.model.id)
                    put("max_tokens", maxTokens)
                    put("stream", true)
                    if (systemPrompt != null) {
                        put("system", systemPrompt)
                    }
                    if (toolsArray.length() > 0) {
                        put("tools", toolsArray)
                    }
                    settings.temperature?.let { put("temperature", it.coerceIn(0f, 1f).toDouble()) }
                    settings.topP?.let { put("top_p", it.coerceIn(0f, 1f).toDouble()) }

                    val thinkingId = settings.thinkingLevel.trim()
                    if (thinkingId.isNotEmpty() && caps.supportedThinkingLevels.any { it.id == thinkingId }) {
                        val budget = when (thinkingId) {
                            "minimal", "low" -> 1024
                            "high", "xhigh" -> 8192
                            else -> 4096
                        }.coerceAtMost((maxTokens - 256).coerceAtLeast(1024))
                        put(
                            "thinking",
                            JSONObject().apply {
                                put("type", "enabled")
                                put("budget_tokens", budget)
                            },
                        )
                    }
                    put("messages", messagesArray)
                }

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
    ): Pair<JSONArray, List<PendingToolUse>> {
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

            val textBuffer = StringBuilder()
            val toolUsesByIndex = mutableMapOf<Int, PendingToolUse>()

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
                                if (block.optString("type") == "tool_use" && index >= 0) {
                                    val id = block.optString("id")
                                    val name = block.optString("name")
                                    if (id.isNotBlank() && name.isNotBlank()) {
                                        toolUsesByIndex[index] = PendingToolUse(id = id, name = name)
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
                                            textBuffer.append(t)
                                            callbacks.onTextDelta(t)
                                        }
                                    }
                                    "thinking_delta" -> {
                                        val t = delta.optString("thinking")
                                        if (t.isNotEmpty()) callbacks.onThoughtDelta(t)
                                    }
                                    "input_json_delta" -> {
                                        val partial = delta.optString("partial_json")
                                        if (partial.isNotEmpty()) {
                                            toolUsesByIndex[index]?.inputBuffer?.append(partial)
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

            val orderedTools = toolUsesByIndex.entries.sortedBy { it.key }.map { it.value }
            val assistantBlocks = JSONArray().apply {
                if (textBuffer.isNotEmpty()) {
                    put(
                        JSONObject().apply {
                            put("type", "text")
                            put("text", textBuffer.toString())
                        },
                    )
                }
                orderedTools.forEach { tu ->
                    val inputObj = runCatching {
                        JSONObject(tu.inputBuffer.toString().ifBlank { "{}" })
                    }.getOrElse { JSONObject() }
                    put(
                        JSONObject().apply {
                            put("type", "tool_use")
                            put("id", tu.id)
                            put("name", tu.name)
                            put("input", inputObj)
                        },
                    )
                }
            }

            return assistantBlocks to orderedTools
        } finally {
            conn.disconnect()
        }
    }
}
