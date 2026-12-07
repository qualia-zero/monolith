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

/**
 * Generic OpenAI-compatible provider supporting standard `/models`, `/chat/completions`,
 * and `/images/generations` endpoints (e.g. Venice AI, OpenAI, OpenRouter, Ollama, Groq).
 */
object OpenAiCompatibleAiProvider : AiProvider {

    override val type: AiProviderType = AiProviderType.OPENAI_COMPATIBLE

    private const val MAX_TOOL_ROUNDS = 6
    private const val TEXT_ATTACHMENT_MAX_CHARS = 32_000

    private val modelsCache = ConcurrentHashMap<String, List<AiModelOption>>()

    private fun chatCapabilities(supportsWebSearch: Boolean = false) = AiModelCapabilities(
        supportsTextOutput = true,
        supportsImageOutput = false,
        supportsImageInput = true,
        supportsDocumentInput = false,
        supportsAudioInput = false,
        supportsVideoInput = false,
        supportsFunctionCalling = true,
        supportsStreaming = true,
        supportsWebSearch = supportsWebSearch,
        supportsServerSideHistory = false,
        maxTemperature = 2.0f,
    )

    private fun imageCapabilities() = AiModelCapabilities(
        supportsTextOutput = false,
        supportsImageOutput = true,
        supportsImageInput = false,
        supportsStreaming = false,
        supportedAspectRatios = listOf("1:1", "16:9", "9:16", "4:3", "3:4"),
        supportedImageSizes = listOf("1K", "2K"),
        supportsServerSideHistory = false,
    )

    private val FALLBACK_MODELS = listOf(
        AiModelOption(
            id = "llama-3.3-70b",
            label = "Llama 3.3 70B",
            providerType = AiProviderType.OPENAI_COMPATIBLE,
            family = AiModelFamily.CHAT,
            folder = "Llama",
            capabilities = chatCapabilities(),
        ),
        AiModelOption(
            id = "gpt-4o",
            label = "GPT-4o",
            providerType = AiProviderType.OPENAI_COMPATIBLE,
            family = AiModelFamily.CHAT,
            folder = "OpenAI",
            capabilities = chatCapabilities(),
        ),
    )

    internal fun classifyOpenAiFolder(
        id: String,
        isImage: Boolean,
    ): String {
        if (isImage) return "Bildgenerierung"
        val lower = id.lowercase()
        if (lower.contains("/")) {
            val prefix = lower.substringBefore("/").trim()
            if (prefix.isNotEmpty()) {
                return prefix.split('-', '_')
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { part ->
                        when (part) {
                            "deepseek" -> "DeepSeek"
                            "openai" -> "OpenAI"
                            "qwen" -> "Qwen"
                            else -> part.replaceFirstChar { ch ->
                                if (ch.isLowerCase()) ch.titlecase() else ch.toString()
                            }
                        }
                    }
            }
        }
        return when {
            lower.contains("llama") -> "Llama"
            lower.contains("deepseek") -> "DeepSeek"
            lower.contains("qwen") -> "Qwen"
            lower.contains("mistral") || lower.contains("mixtral") -> "Mistral"
            lower.startsWith("gpt") || lower.startsWith("o1") || lower.startsWith("o3") || lower.startsWith("o4") -> "OpenAI"
            lower.contains("venice") -> "Venice"
            lower.contains("gemma") -> "Gemma"
            lower.contains("claude") -> "Claude"
            lower.contains("gemini") -> "Gemini"
            else -> "Chat"
        }
    }

    override fun fallbackModels(): List<AiModelOption> = FALLBACK_MODELS

    override fun getCachedModels(account: AiProviderAccount): List<AiModelOption>? {
        val cacheKey = "${account.resolvedBaseUrl}|${account.apiKey.trim()}"
        return modelsCache[cacheKey]?.takeIf { it.isNotEmpty() }
    }

    override suspend fun fetchModels(
        account: AiProviderAccount,
        forceRefresh: Boolean,
    ): Result<List<AiModelOption>> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = account.resolvedBaseUrl
            val apiKey = account.apiKey.trim()
            val cacheKey = "$baseUrl|$apiKey"

            if (!forceRefresh) {
                modelsCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@runCatching it }
            }

            val conn = (URL("$baseUrl/models").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/json")
                if (apiKey.isNotEmpty()) {
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val errBody = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val msg = runCatching {
                        JSONObject(errBody).optJSONObject("error")?.optString("message")
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                    throw IllegalStateException(msg ?: "Modelle konnten nicht geladen werden ($code).")
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
                val isVenice = baseUrl.contains("venice.ai", ignoreCase = true)

                val parsed = buildList {
                    for (i in 0 until data.length()) {
                        val obj = data.optJSONObject(i) ?: continue
                        val id = obj.optString("id").trim()
                        if (id.isBlank()) continue
                        val typeStr = obj.optString("type").lowercase()
                        val modelSpec = obj.optJSONObject("model_spec")
                        val modelName = modelSpec?.optString("name")?.takeIf { it.isNotBlank() } ?: id
                        val isImage = typeStr == "image" ||
                            id.contains("flux", ignoreCase = true) ||
                            id.contains("dall-e", ignoreCase = true) ||
                            id.contains("sdxl", ignoreCase = true) ||
                            id.contains("imagen", ignoreCase = true)
                        if (typeStr == "embedding" || typeStr == "tts" || typeStr == "asr") continue

                        val caps = if (isImage) {
                            imageCapabilities()
                        } else {
                            val specCaps = modelSpec?.optJSONObject("capabilities")
                            val webSearch = isVenice && (specCaps?.optBoolean("supportsWebSearch", true) ?: true)
                            chatCapabilities(supportsWebSearch = webSearch)
                        }
                        add(
                            AiModelOption(
                                id = id,
                                label = modelName,
                                providerType = AiProviderType.OPENAI_COMPATIBLE,
                                family = if (isImage) AiModelFamily.IMAGE else AiModelFamily.CHAT,
                                folder = classifyOpenAiFolder(id, isImage),
                                capabilities = caps,
                            ),
                        )
                    }
                }.sortedWith(
                    compareBy<AiModelOption> { it.family.ordinal }
                        .thenBy { it.folder.lowercase() }
                        .thenBy { it.label.lowercase() },
                )

                if (parsed.isEmpty()) {
                    throw IllegalStateException("Keine kompatiblen Modelle gefunden.")
                }
                modelsCache[cacheKey] = parsed
                parsed
            } finally {
                conn.disconnect()
            }
        }
    }

    override suspend fun sendMessage(
        context: Context,
        account: AiProviderAccount,
        request: AiChatRequest,
        callbacks: AiStreamCallbacks,
    ): Result<AiTurnOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = account.resolvedBaseUrl
            val apiKey = account.apiKey.trim()

            if (request.model.capabilities.supportsImageOutput && !request.model.capabilities.supportsTextOutput) {
                return@runCatching generateImage(context, baseUrl, apiKey, request, callbacks)
            }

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
                ExplorerAiTools.toolDeclarationsOpenAiJson(
                    readToolsEnabled = true,
                    writeToolsEnabled = settings.writeToolsEnabled,
                    terminalEnabled = settings.terminalEnabled,
                )
            } else {
                JSONArray()
            }

            val messages = JSONArray()
            if (systemPrompt != null) {
                messages.put(
                    JSONObject().apply {
                        put("role", "system")
                        put("content", systemPrompt)
                    },
                )
            }
            for (hist in request.history) {
                messages.put(
                    JSONObject().apply {
                        put("role", if (hist.isUser) "user" else "assistant")
                        put("content", buildUserContent(hist.text, hist.attachments))
                    },
                )
            }
            messages.put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", buildUserContent(request.userText, request.attachments))
                },
            )

            val isVenice = baseUrl.contains("venice.ai", ignoreCase = true)
            var round = 0
            while (round < MAX_TOOL_ROUNDS && currentCoroutineContext().isActive) {
                round++
                val body = JSONObject().apply {
                    put("model", request.model.id)
                    put("stream", true)
                    put("messages", messages)
                    if (toolsArray.length() > 0) {
                        put("tools", toolsArray)
                    }
                    settings.temperature?.let { put("temperature", it.coerceIn(0f, 2f).toDouble()) }
                    settings.topP?.let { put("top_p", it.coerceIn(0f, 1f).toDouble()) }
                    settings.maxOutputTokens?.takeIf { it > 0 }?.let { put("max_tokens", it) }
                    if (isVenice && settings.webSearchEnabled) {
                        put(
                            "venice_parameters",
                            JSONObject().apply {
                                put("enable_web_search", "on")
                            },
                        )
                    }
                }

                val (assistantText, toolCalls) = executeChatStream(baseUrl, apiKey, body, callbacks)
                if (toolCalls.isEmpty()) {
                    callbacks.onToolStatus(null)
                    return@runCatching AiTurnOutput()
                }

                val toolCallsJson = JSONArray()
                toolCalls.forEach { tc ->
                    toolCallsJson.put(
                        JSONObject().apply {
                            put("id", tc.id)
                            put("type", "function")
                            put(
                                "function",
                                JSONObject().apply {
                                    put("name", tc.name)
                                    put("arguments", tc.argsBuffer.toString().ifBlank { "{}" })
                                },
                            )
                        },
                    )
                }

                messages.put(
                    JSONObject().apply {
                        put("role", "assistant")
                        if (assistantText.isNotEmpty()) put("content", assistantText) else put("content", JSONObject.NULL)
                        put("tool_calls", toolCallsJson)
                    },
                )

                for (tc in toolCalls) {
                    callbacks.onToolStatus("Tool: ${tc.name}…")
                    val argsJson = runCatching {
                        JSONObject(tc.argsBuffer.toString().ifBlank { "{}" })
                    }.getOrElse { JSONObject() }

                    val outputText = ExplorerAiTools.execute(
                        name = tc.name,
                        arguments = argsJson,
                        currentDirectory = request.currentDirectory,
                        readToolsEnabled = settings.readToolsEnabled,
                        writeToolsEnabled = settings.writeToolsEnabled,
                        terminalEnabled = settings.terminalEnabled,
                    )

                    callbacks.onToolCallTrace(
                        ToolCallTrace(
                            name = tc.name,
                            arguments = argsJson.toString(),
                            resultPreview = outputText.take(260),
                        ),
                    )

                    messages.put(
                        JSONObject().apply {
                            put("role", "tool")
                            put("tool_call_id", tc.id)
                            put("content", outputText)
                        },
                    )
                }
                callbacks.onToolStatus(null)
            }

            callbacks.onToolStatus(null)
            AiTurnOutput()
        }
    }

    private fun generateImage(
        context: Context,
        baseUrl: String,
        apiKey: String,
        request: AiChatRequest,
        callbacks: AiStreamCallbacks,
    ): AiTurnOutput {
        callbacks.onToolStatus("Bild wird generiert…")
        val sizeStr = when (request.settings.imageSize) {
            "2K" -> "1536x1536"
            "4K" -> "2048x2048"
            else -> when (request.settings.imageAspectRatio) {
                "16:9" -> "1344x768"
                "9:16" -> "768x1344"
                "4:3" -> "1152x896"
                "3:4" -> "896x1152"
                else -> "1024x1024"
            }
        }
        val body = JSONObject().apply {
            put("model", request.model.id)
            put("prompt", request.userText)
            if (request.settings.imageAspectRatio.isNotBlank() || request.settings.imageSize.isNotBlank()) {
                put("size", sizeStr)
            }
            put("response_format", "b64_json")
        }

        val conn = (URL("$baseUrl/images/generations").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 120_000
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            if (apiKey.isNotEmpty()) {
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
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
                throw IllegalStateException(msg ?: "Bildgenerierung fehlgeschlagen ($code).")
            }
            val resp = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val data = JSONObject(resp).optJSONArray("data") ?: JSONArray()
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val b64 = item.optString("b64_json")
                if (b64.isNotBlank()) {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    val media = saveGeneratedImageBytes(context, bytes, "image/png", i + 1)
                    callbacks.onImageGenerated(media)
                } else {
                    val imgUrl = item.optString("url")
                    if (imgUrl.isNotBlank()) {
                        val bytes = URL(imgUrl).openStream().use { it.readBytes() }
                        val media = saveGeneratedImageBytes(context, bytes, "image/png", i + 1)
                        callbacks.onImageGenerated(media)
                    }
                }
            }
            callbacks.onToolStatus(null)
            return AiTurnOutput()
        } finally {
            conn.disconnect()
        }
    }

    private fun buildUserContent(
        text: String,
        attachments: List<AiAttachment>,
    ): Any {
        if (attachments.isEmpty()) return text
        val parts = JSONArray()
        for (att in attachments) {
            val file = File(att.localPath)
            if (!file.exists() || !file.isFile) continue
            when (att.kind) {
                AiAttachmentKind.IMAGE -> {
                    val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                    parts.put(
                        JSONObject().apply {
                            put("type", "image_url")
                            put(
                                "image_url",
                                JSONObject().put("url", "data:${att.mimeType};base64,$b64"),
                            )
                        },
                    )
                }
                AiAttachmentKind.TEXT_FILE -> {
                    val content = runCatching {
                        file.bufferedReader(Charsets.UTF_8).use { reader ->
                            val buf = CharArray(TEXT_ATTACHMENT_MAX_CHARS)
                            val read = reader.read(buf)
                            if (read <= 0) "" else String(buf, 0, read)
                        }
                    }.getOrDefault("")
                    parts.put(
                        JSONObject().apply {
                            put("type", "text")
                            put("text", "[Datei: ${att.fileName}]\n$content")
                        },
                    )
                }
                else -> Unit
            }
        }
        if (text.isNotBlank() || parts.length() == 0) {
            parts.put(
                JSONObject().apply {
                    put("type", "text")
                    put("text", text.ifBlank { "Analysiere den Anhang." })
                },
            )
        }
        return parts
    }

    private data class PendingOpenAiToolCall(
        var id: String = "",
        var name: String = "",
        val argsBuffer: StringBuilder = StringBuilder(),
    )

    private suspend fun executeChatStream(
        baseUrl: String,
        apiKey: String,
        body: JSONObject,
        callbacks: AiStreamCallbacks,
    ): Pair<String, List<PendingOpenAiToolCall>> {
        val conn = (URL("$baseUrl/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 120_000
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "text/event-stream")
            if (apiKey.isNotEmpty()) {
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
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
                throw IllegalStateException(msg ?: "API-Fehler ($code).")
            }

            val textBuffer = StringBuilder()
            val toolCallsByIndex = mutableMapOf<Int, PendingOpenAiToolCall>()

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (currentCoroutineContext().isActive) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val payload = line.removePrefix("data:").trim()
                    if (payload == "[DONE]" || payload.isEmpty()) continue

                    val obj = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                    val choices = obj.optJSONArray("choices") ?: continue
                    if (choices.length() == 0) continue
                    val delta = choices.optJSONObject(0)?.optJSONObject("delta") ?: continue

                    val reasoning = delta.optString("reasoning_content")
                    if (reasoning.isNotEmpty()) {
                        callbacks.onThoughtDelta(reasoning)
                    }
                    val content = delta.optString("content")
                    if (content.isNotEmpty()) {
                        textBuffer.append(content)
                        callbacks.onTextDelta(content)
                    }
                    val tcArr = delta.optJSONArray("tool_calls")
                    if (tcArr != null) {
                        for (i in 0 until tcArr.length()) {
                            val tcObj = tcArr.optJSONObject(i) ?: continue
                            val idx = tcObj.optInt("index", i)
                            val entry = toolCallsByIndex.getOrPut(idx) { PendingOpenAiToolCall() }
                            tcObj.optString("id").takeIf { it.isNotBlank() }?.let { entry.id = it }
                            val fn = tcObj.optJSONObject("function")
                            if (fn != null) {
                                fn.optString("name").takeIf { it.isNotBlank() }?.let { entry.name = it }
                                fn.optString("arguments").takeIf { it.isNotEmpty() }?.let {
                                    entry.argsBuffer.append(it)
                                }
                            }
                        }
                    }
                }
            }

            val orderedCalls = toolCallsByIndex.entries
                .sortedBy { it.key }
                .map { it.value }
                .filter { it.id.isNotBlank() && it.name.isNotBlank() }

            return textBuffer.toString() to orderedCalls
        } finally {
            conn.disconnect()
        }
    }
}
