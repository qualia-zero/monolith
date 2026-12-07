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

object GeminiAiProvider : AiProvider {

    override val type: AiProviderType = AiProviderType.GEMINI

    private const val API_REVISION = "2026-05-20"
    private const val MAX_TOOL_ROUNDS = 6
    private const val INLINE_MAX_BYTES = 14 * 1024 * 1024L
    private const val TEXT_ATTACHMENT_MAX_CHARS = 32_000

    val THINKING_MINIMAL = ThinkingLevelOption("minimal", "Minimal")
    val THINKING_LOW = ThinkingLevelOption("low", "Niedrig")
    val THINKING_MEDIUM = ThinkingLevelOption("medium", "Mittel")
    val THINKING_HIGH = ThinkingLevelOption("high", "Hoch")
    val THINKING_XHIGH = ThinkingLevelOption("xhigh", "Sehr hoch")

    val NANO_BANANA_ASPECT_RATIOS = listOf(
        "1:1", "16:9", "9:16", "4:3", "3:4", "3:2", "2:3", "4:5", "5:4", "1:4", "4:1", "1:8", "8:1",
    )
    val NANO_BANANA_IMAGE_SIZES = listOf("1K", "2K", "4K")

    private val EXCLUDED_MODEL_MARKERS = listOf("embedding", "aqa", "tuning")
    private val GEMINI_OTHER_SPECIALIZED_MARKERS = listOf(
        "robotics", "computer-use", "omni", "decision", "vision",
        "deep-research", "veo", "lyria", "genie", "learnlm",
    )
    private val GEMINI_VERSION_REGEX = Regex("""^gemini-(\d+)(?:\.(\d+))?""")
    private val DATED_OR_PREVIEW_REGEX = Regex("""-(?:\d{3,}|exp|preview|latest)(?:-|$)""")

    private val modelsCache = ConcurrentHashMap<String, List<AiModelOption>>()

    private fun geminiTextCapabilities(
        thinkingLevels: List<ThinkingLevelOption>,
        defaultThinkingLevelId: String = "",
    ) = AiModelCapabilities(
        supportsTextOutput = true,
        supportsImageOutput = false,
        supportsImageInput = true,
        supportsDocumentInput = true,
        supportsAudioInput = true,
        supportsVideoInput = true,
        supportsFunctionCalling = true,
        supportsStreaming = true,
        supportsWebSearch = true,
        supportsUrlContext = true,
        supportsCodeExecution = true,
        supportedThinkingLevels = thinkingLevels,
        defaultThinkingLevelId = defaultThinkingLevelId,
        supportsServerSideHistory = true,
        maxTemperature = 2.0f,
    )

    private fun nanoBananaCapabilities(thinkingLevels: List<ThinkingLevelOption> = emptyList()) = AiModelCapabilities(
        supportsTextOutput = true,
        supportsImageOutput = true,
        supportsImageInput = true,
        supportsDocumentInput = false,
        supportsAudioInput = false,
        supportsVideoInput = false,
        supportsFunctionCalling = false,
        supportsStreaming = true,
        supportsWebSearch = true,
        supportsImageSearch = true,
        supportsUrlContext = false,
        supportsCodeExecution = false,
        supportedThinkingLevels = thinkingLevels,
        supportedAspectRatios = NANO_BANANA_ASPECT_RATIOS,
        supportedImageSizes = NANO_BANANA_IMAGE_SIZES,
        supportsServerSideHistory = true,
        maxTemperature = 2.0f,
    )

    private val FALLBACK_MODELS: List<AiModelOption> = listOf(
        AiModelOption(
            id = "gemini-4-hydrogen",
            label = "Gemini 4 Hydrogen",
            providerType = AiProviderType.GEMINI,
            family = AiModelFamily.GEMINI,
            capabilities = geminiTextCapabilities(
                listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH, THINKING_XHIGH),
                defaultThinkingLevelId = "high",
            ),
        ),
        AiModelOption(
            id = "gemini-4-neon",
            label = "Gemini 4 Neon",
            providerType = AiProviderType.GEMINI,
            family = AiModelFamily.GEMINI,
            capabilities = geminiTextCapabilities(
                listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH, THINKING_XHIGH),
                defaultThinkingLevelId = "high",
            ),
        ),
        AiModelOption(
            id = "gemini-4-carbon",
            label = "Gemini 4 Carbon",
            providerType = AiProviderType.GEMINI,
            family = AiModelFamily.GEMINI,
            capabilities = geminiTextCapabilities(
                listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
                defaultThinkingLevelId = "medium",
            ),
        ),
        AiModelOption(
            id = "gemini-4-argon",
            label = "Gemini 4 Argon",
            providerType = AiProviderType.GEMINI,
            family = AiModelFamily.GEMINI,
            capabilities = geminiTextCapabilities(
                listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
                defaultThinkingLevelId = "medium",
            ),
        ),
        AiModelOption(
            id = "gemini-3.5-flash-lite",
            label = "Gemini 3.5 Flash-Lite",
            providerType = AiProviderType.GEMINI,
            family = AiModelFamily.GEMINI,
            capabilities = geminiTextCapabilities(
                listOf(THINKING_MINIMAL, THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
                defaultThinkingLevelId = "minimal",
            ),
        ),
        AiModelOption(
            id = "gemini-nano-banana-2.1",
            label = "Nano Banana 2.1",
            providerType = AiProviderType.GEMINI,
            family = AiModelFamily.NANO_BANANA,
            capabilities = nanoBananaCapabilities(),
        ),
        AiModelOption(
            id = "gemini-3-pro-image",
            label = "Nano Banana Pro",
            providerType = AiProviderType.GEMINI,
            family = AiModelFamily.NANO_BANANA,
            capabilities = nanoBananaCapabilities(),
        ),
        AiModelOption(
            id = "gemini-3.1-flash-lite-image",
            label = "Nano Banana 2 Lite",
            providerType = AiProviderType.GEMINI,
            family = AiModelFamily.NANO_BANANA,
            capabilities = nanoBananaCapabilities(),
        ),
    )

    override fun fallbackModels(): List<AiModelOption> = FALLBACK_MODELS

    override fun getCachedModels(account: AiProviderAccount): List<AiModelOption>? {
        val cacheKey = "${account.resolvedBaseUrl}|${account.apiKey.trim()}"
        if (account.apiKey.isBlank()) return null
        return modelsCache[cacheKey]?.takeIf { it.isNotEmpty() }
    }

    override suspend fun fetchModels(
        account: AiProviderAccount,
        forceRefresh: Boolean,
    ): Result<List<AiModelOption>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmedKey = account.apiKey.trim()
            require(trimmedKey.isNotEmpty()) { "API-Key fehlt." }
            val baseUrl = account.resolvedBaseUrl
            val cacheKey = "$baseUrl|$trimmedKey"

            if (!forceRefresh) {
                modelsCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@runCatching it }
            }

            val encodedKey = URLEncoder.encode(trimmedKey, "UTF-8")
            val pages = mutableListOf<String>()
            var pageToken: String? = null
            var pageCount = 0

            do {
                pageCount++
                val urlStr = buildString {
                    append("$baseUrl/models?pageSize=1000&key=$encodedKey")
                    if (!pageToken.isNullOrBlank()) {
                        append("&pageToken=")
                        append(URLEncoder.encode(pageToken, "UTF-8"))
                    }
                }
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        val errorBody = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                        val parsedMessage = runCatching {
                            JSONObject(errorBody).optJSONObject("error")?.optString("message")
                        }.getOrNull()?.takeIf { it.isNotBlank() }
                        throw IllegalStateException(parsedMessage ?: "Modelle konnten nicht geladen werden ($code).")
                    }
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    pages.add(body)
                    pageToken = runCatching {
                        JSONObject(body).optString("nextPageToken").takeIf { it.isNotBlank() }
                    }.getOrNull()
                } finally {
                    conn.disconnect()
                }
            } while (!pageToken.isNullOrBlank() && pageCount < 5)

            val parsed = parseModelsResponse(pages)
            if (parsed.isEmpty()) {
                throw IllegalStateException("Keine kompatiblen Gemini-Modelle gefunden.")
            }
            modelsCache[cacheKey] = parsed
            parsed
        }
    }

    internal data class RawModelDescriptor(
        val name: String,
        val baseModelId: String = "",
        val displayName: String = "",
        val description: String = "",
        val supportedGenerationMethods: List<String> = emptyList(),
        val thinking: Boolean? = null,
        val temperature: Float? = null,
        val maxTemperature: Float? = null,
        val topP: Float? = null,
        val outputTokenLimit: Int? = null,
    )

    internal fun parseModelsResponse(pages: List<String>): List<AiModelOption> {
        val descriptors = buildList {
            for (rawPage in pages) {
                val root = runCatching { JSONObject(rawPage) }.getOrNull() ?: continue
                val modelsArray = root.optJSONArray("models") ?: continue
                for (i in 0 until modelsArray.length()) {
                    val obj = modelsArray.optJSONObject(i) ?: continue
                    val methods = obj.optJSONArray("supportedGenerationMethods")
                    val methodList = if (methods != null) {
                        (0 until methods.length()).mapNotNull { idx ->
                            methods.optString(idx).takeIf { it.isNotBlank() }
                        }
                    } else {
                        emptyList()
                    }
                    val apiThinkingFlag: Boolean? = if (obj.has("thinking") && !obj.isNull("thinking")) {
                        obj.optBoolean("thinking")
                    } else {
                        null
                    }
                    val apiTemperature = if (obj.has("temperature") && !obj.isNull("temperature")) {
                        obj.optDouble("temperature").toFloat()
                    } else {
                        null
                    }
                    val apiMaxTemperature = if (obj.has("maxTemperature") && !obj.isNull("maxTemperature")) {
                        obj.optDouble("maxTemperature").toFloat()
                    } else {
                        null
                    }
                    val apiTopP = if (obj.has("topP") && !obj.isNull("topP")) {
                        obj.optDouble("topP").toFloat()
                    } else {
                        null
                    }
                    val apiOutputLimit = obj.optInt("outputTokenLimit", 0).takeIf { it > 0 }
                    add(
                        RawModelDescriptor(
                            name = obj.optString("name").trim(),
                            baseModelId = obj.optString("baseModelId").trim(),
                            displayName = obj.optString("displayName").trim(),
                            description = obj.optString("description").trim(),
                            supportedGenerationMethods = methodList,
                            thinking = apiThinkingFlag,
                            temperature = apiTemperature,
                            maxTemperature = apiMaxTemperature,
                            topP = apiTopP,
                            outputTokenLimit = apiOutputLimit,
                        ),
                    )
                }
            }
        }
        return filterAndSortModels(descriptors)
    }

    internal fun filterAndSortModels(descriptors: List<RawModelDescriptor>): List<AiModelOption> {
        val byId = LinkedHashMap<String, AiModelOption>()
        for (item in descriptors) {
            val id = item.name.removePrefix("models/").ifBlank { item.baseModelId }
            if (id.isBlank()) continue
            val lowerId = id.lowercase()
            val lowerDisplay = item.displayName.lowercase()
            if (EXCLUDED_MODEL_MARKERS.any { lowerId.contains(it) }) continue

            if (item.supportedGenerationMethods.isNotEmpty()) {
                val supportsChat = item.supportedGenerationMethods.any {
                    it == "generateContent" || it == "createInteraction"
                }
                if (!supportsChat) continue
            }

            val family = classifyModelFamily(lowerId, lowerDisplay)
            val displayName = formatModelDisplayName(id)
            val levels = resolveThinkingLevels(lowerId, item.thinking)
            val defaultLevelId = resolveDefaultThinkingLevelId(lowerId, levels)
            val capabilities = resolveCapabilities(family, levels, defaultLevelId).copy(
                maxTemperature = item.maxTemperature ?: 2.0f,
                defaultTemperature = item.temperature,
                defaultTopP = item.topP,
                defaultOutputTokenLimit = item.outputTokenLimit,
            )

            byId.putIfAbsent(
                id,
                AiModelOption(
                    id = id,
                    label = displayName,
                    providerType = AiProviderType.GEMINI,
                    description = item.description.trim(),
                    family = family,
                    capabilities = capabilities,
                ),
            )
        }

        return byId.values.sortedWith(
            compareBy<AiModelOption> { it.family.ordinal }
                .thenByDescending { modelVersionRank(it.id) }
                .thenBy { if (DATED_OR_PREVIEW_REGEX.containsMatchIn(it.id.lowercase())) 1 else 0 }
                .thenBy { it.label.lowercase() },
        )
    }

    internal fun resolveDefaultThinkingLevelId(
        modelIdLower: String,
        levels: List<ThinkingLevelOption>,
    ): String {
        if (levels.isEmpty()) return ""
        return when {
            modelIdLower.startsWith("gemini-4-neon") ||
                modelIdLower.startsWith("gemini-4-hydrogen") ||
                modelIdLower.startsWith("gemini-3-pro") -> "high"

            modelIdLower.startsWith("gemini-3.5-flash-lite") ||
                modelIdLower.startsWith("gemini-3.1-flash-lite") -> "minimal"

            modelIdLower.startsWith("gemini-4-carbon") ||
                modelIdLower.startsWith("gemini-4-argon") ||
                modelIdLower.startsWith("gemini-3.8-flash") ||
                modelIdLower.startsWith("gemini-3.6-flash") -> "medium"

            else -> levels.firstOrNull { it.id == "medium" }?.id ?: levels.first().id
        }
    }

    internal fun resolveCapabilities(
        family: AiModelFamily,
        thinkingLevels: List<ThinkingLevelOption>,
        defaultThinkingLevelId: String = "",
    ): AiModelCapabilities = when (family) {
        AiModelFamily.NANO_BANANA -> nanoBananaCapabilities(thinkingLevels)
        AiModelFamily.GEMINI -> geminiTextCapabilities(thinkingLevels, defaultThinkingLevelId)
        AiModelFamily.GEMMA -> AiModelCapabilities(
            supportsTextOutput = true,
            supportsImageInput = true,
            supportsStreaming = true,
            supportsServerSideHistory = true,
            supportedThinkingLevels = thinkingLevels,
            defaultThinkingLevelId = defaultThinkingLevelId,
        )
        AiModelFamily.AUDIO_SPEECH -> AiModelCapabilities(
            supportsTextOutput = true,
            supportsAudioInput = true,
            supportsStreaming = true,
            supportsServerSideHistory = true,
        )
        else -> AiModelCapabilities(
            supportsTextOutput = true,
            supportsImageInput = true,
            supportsDocumentInput = true,
            supportsStreaming = true,
            supportedThinkingLevels = thinkingLevels,
            defaultThinkingLevelId = defaultThinkingLevelId,
            supportsServerSideHistory = true,
        )
    }

    internal fun classifyModelFamily(
        lowerId: String,
        lowerDisplay: String,
    ): AiModelFamily = when {
        lowerId.startsWith("gemma") || lowerDisplay.startsWith("gemma") ->
            AiModelFamily.GEMMA
        lowerId.contains("banana") ||
            lowerDisplay.contains("banana") ||
            lowerId.contains("image") ||
            lowerId.contains("imagen") ->
            AiModelFamily.NANO_BANANA
        lowerId.contains("tts") ||
            lowerId.contains("audio") ||
            lowerId.contains("live") ->
            AiModelFamily.AUDIO_SPEECH
        GEMINI_VERSION_REGEX.containsMatchIn(lowerId) &&
            GEMINI_OTHER_SPECIALIZED_MARKERS.none { lowerId.contains(it) } ->
            AiModelFamily.GEMINI
        else -> AiModelFamily.OTHER
    }

    internal fun resolveThinkingLevels(
        modelIdLower: String,
        apiThinkingFlag: Boolean?,
    ): List<ThinkingLevelOption> {
        if (apiThinkingFlag == false) return emptyList()
        return when {
            modelIdLower.startsWith("gemini-4-neon") ||
                modelIdLower.startsWith("gemini-4-hydrogen") ->
                listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH, THINKING_XHIGH)

            modelIdLower.startsWith("gemini-3.6-flash") ||
                modelIdLower.startsWith("gemini-3.5-flash-lite") ||
                modelIdLower.startsWith("gemini-3.1-flash-lite") ||
                modelIdLower.startsWith("gemini-3-flash") ->
                listOf(THINKING_MINIMAL, THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH)

            modelIdLower.startsWith("gemini-3-pro") ->
                listOf(THINKING_LOW, THINKING_HIGH)

            apiThinkingFlag == true ||
                modelIdLower.startsWith("gemini-4-") ||
                modelIdLower.startsWith("gemini-3.8-") ||
                modelIdLower.startsWith("gemini-3.1-") ||
                modelIdLower.startsWith("gemini-2.5-") ||
                (modelVersionRank(modelIdLower) >= 500) ->
                listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH)

            else -> emptyList()
        }
    }

    private fun modelVersionRank(modelId: String): Int {
        val match = GEMINI_VERSION_REGEX.find(modelId.lowercase()) ?: return 0
        val major = match.groupValues[1].toIntOrNull() ?: 0
        val minor = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
        return major * 100 + minor
    }

    private fun formatModelDisplayName(id: String): String {
        return id.split('-')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                val lower = part.lowercase()
                when {
                    lower == "tts" -> "TTS"
                    lower == "it" -> "IT"
                    lower == "er" -> "ER"
                    lower == "qa" -> "QA"
                    lower.matches(Regex("""^\d+[bm]$""")) -> lower.uppercase()
                    else -> part.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase() else ch.toString()
                    }
                }
            }
    }

    private data class PendingFunctionCall(
        val id: String,
        val name: String,
        val argsBuffer: StringBuilder = StringBuilder(),
        var directArguments: JSONObject? = null,
    )

    private data class TurnResult(
        val interactionId: String?,
        val status: String?,
        val functionCalls: List<PendingFunctionCall>,
    )

    override suspend fun sendMessage(
        context: Context,
        account: AiProviderAccount,
        request: AiChatRequest,
        callbacks: AiStreamCallbacks,
    ): Result<AiTurnOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = account.apiKey.trim()
            require(apiKey.isNotEmpty()) { "Gemini-API-Key fehlt." }
            val baseUrl = account.resolvedBaseUrl
            val settings = request.settings
            val caps = request.model.capabilities

            val resolvedPrompt = AiPromptBuilder.buildSystemPrompt(
                instructions = settings.instructions,
                currentDirectory = request.currentDirectory,
                readToolsEnabled = settings.readToolsEnabled && caps.supportsFunctionCalling,
                writeToolsEnabled = settings.writeToolsEnabled,
                terminalEnabled = settings.terminalEnabled,
            )

            val toolsArray = buildToolsArray(request)
            val generationConfig = buildGenerationConfig(request)
            val responseFormat = buildResponseFormat(request)

            val useServerHistory = settings.serverSideHistory && caps.supportsServerSideHistory
            var activePrevId = if (useServerHistory) request.previousInteractionId else null

            val initialInput = buildInitialInput(
                baseUrl = baseUrl,
                apiKey = apiKey,
                request = request,
                includeHistoryInInput = !useServerHistory && request.history.isNotEmpty(),
                callbacks = callbacks,
            )

            var currentInput: Any = initialInput
            var round = 0
            var imageCounter = 0

            while (round < MAX_TOOL_ROUNDS && currentCoroutineContext().isActive) {
                round++
                val body = JSONObject().apply {
                    put("model", request.model.id)
                    put("stream", true)
                    if (!useServerHistory) {
                        put("store", false)
                    }
                    if (generationConfig != null && generationConfig.length() > 0) {
                        put("generation_config", generationConfig)
                    }
                    if (responseFormat != null) {
                        put("response_format", responseFormat)
                    }
                    if (toolsArray.length() > 0) {
                        put("tools", toolsArray)
                    }
                    if (resolvedPrompt != null && activePrevId == null) {
                        put("system_instruction", resolvedPrompt)
                    }
                    if (activePrevId != null) {
                        put("previous_interaction_id", activePrevId)
                    }
                    put("input", currentInput)
                }

                val turn = executeStreamingTurn(
                    context = context,
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    requestBody = body,
                    onImageDelta = { bytes, mime ->
                        imageCounter++
                        val media = saveGeneratedImageBytes(context, bytes, mime, imageCounter)
                        callbacks.onImageGenerated(media)
                    },
                    callbacks = callbacks,
                )

                if (turn.interactionId != null && useServerHistory) {
                    activePrevId = turn.interactionId
                }

                if (turn.functionCalls.isEmpty()) {
                    callbacks.onToolStatus(null)
                    return@runCatching AiTurnOutput(interactionId = activePrevId)
                }

                val toolResults = JSONArray()
                for (call in turn.functionCalls) {
                    callbacks.onToolStatus("Tool: ${call.name}…")
                    val bufferedRaw = call.argsBuffer.toString().trim()
                    val argsJson = if (bufferedRaw.isNotEmpty()) {
                        runCatching { JSONObject(bufferedRaw) }.getOrElse {
                            call.directArguments ?: JSONObject()
                        }
                    } else {
                        call.directArguments ?: JSONObject()
                    }

                    val outputText = ExplorerAiTools.execute(
                        name = call.name,
                        arguments = argsJson,
                        currentDirectory = request.currentDirectory,
                        readToolsEnabled = settings.readToolsEnabled,
                        writeToolsEnabled = settings.writeToolsEnabled,
                        terminalEnabled = settings.terminalEnabled,
                    )

                    callbacks.onToolCallTrace(
                        ToolCallTrace(
                            name = call.name,
                            arguments = argsJson.toString(),
                            resultPreview = outputText.take(260),
                        ),
                    )

                    toolResults.put(
                        JSONObject().apply {
                            put("type", "function_result")
                            put("name", call.name)
                            put("call_id", call.id)
                            put(
                                "result",
                                JSONObject().apply {
                                    put(
                                        "content",
                                        JSONArray().put(
                                            JSONObject().apply {
                                                put("type", "text")
                                                put("text", outputText)
                                            },
                                        ),
                                    )
                                },
                            )
                        },
                    )
                }

                callbacks.onToolStatus(null)
                currentInput = toolResults
            }

            callbacks.onToolStatus(null)
            AiTurnOutput(interactionId = activePrevId)
        }
    }

    private fun buildToolsArray(request: AiChatRequest): JSONArray {
        val settings = request.settings
        val caps = request.model.capabilities
        val arr = JSONArray()

        if (settings.readToolsEnabled && caps.supportsFunctionCalling) {
            val explorerTools = ExplorerAiTools.toolDeclarationsJson(
                readToolsEnabled = true,
                writeToolsEnabled = settings.writeToolsEnabled,
                terminalEnabled = settings.terminalEnabled,
            )
            for (i in 0 until explorerTools.length()) {
                arr.put(explorerTools.get(i))
            }
        }

        if (caps.supportsImageSearch) {
            if (settings.webSearchEnabled || settings.imageSearchEnabled) {
                val searchTypes = JSONArray().apply {
                    if (settings.webSearchEnabled) put("web_search")
                    if (settings.imageSearchEnabled) put("image_search")
                }
                arr.put(
                    JSONObject().apply {
                        put("type", "google_search")
                        put("search_types", searchTypes)
                    },
                )
            }
        } else if (settings.webSearchEnabled && caps.supportsWebSearch) {
            arr.put(JSONObject().put("type", "google_search"))
        }

        if (settings.urlContextEnabled && caps.supportsUrlContext) {
            arr.put(JSONObject().put("type", "url_context"))
        }

        if (settings.codeExecutionEnabled && caps.supportsCodeExecution) {
            arr.put(JSONObject().put("type", "code_execution"))
        }

        return arr
    }

    private fun buildGenerationConfig(request: AiChatRequest): JSONObject? {
        val settings = request.settings
        val caps = request.model.capabilities
        val config = JSONObject()

        val selectedThinking = settings.thinkingLevel.trim()
        if (selectedThinking.isNotEmpty() && caps.supportedThinkingLevels.any { it.id == selectedThinking }) {
            config.put("thinking_level", selectedThinking)
            config.put("thinking_summaries", "auto")
        }

        settings.temperature?.let { temp ->
            config.put("temperature", temp.coerceIn(0f, caps.maxTemperature).toDouble())
        }
        settings.topP?.let { topP ->
            config.put("top_p", topP.coerceIn(0f, 1f).toDouble())
        }
        settings.maxOutputTokens?.takeIf { it > 0 }?.let { maxTokens ->
            config.put("max_output_tokens", maxTokens)
        }

        return if (config.length() > 0) config else null
    }

    private fun buildResponseFormat(request: AiChatRequest): Any? {
        val caps = request.model.capabilities
        if (!caps.supportsImageOutput) return null

        val settings = request.settings
        val imageFormat = JSONObject().apply {
            put("type", "image")
            val ratio = settings.imageAspectRatio.trim()
            if (ratio.isNotEmpty()) {
                put("aspect_ratio", ratio)
            }
            val size = settings.imageSize.trim()
            if (size.isNotEmpty()) {
                put("image_size", size)
            }
        }

        return if (settings.imageIncludeText) {
            JSONArray().apply {
                put(JSONObject().put("type", "text"))
                put(imageFormat)
            }
        } else {
            imageFormat
        }
    }

    private suspend fun buildInitialInput(
        baseUrl: String,
        apiKey: String,
        request: AiChatRequest,
        includeHistoryInInput: Boolean,
        callbacks: AiStreamCallbacks,
    ): Any {
        if (request.attachments.isEmpty() && !includeHistoryInInput) {
            return request.userText
        }

        if (includeHistoryInInput) {
            val turns = JSONArray()
            for (msg in request.history) {
                val content = buildContentParts(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    text = msg.text,
                    attachments = msg.attachments,
                    callbacks = callbacks,
                )
                turns.put(
                    JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "model")
                        put("content", content)
                    },
                )
            }
            turns.put(
                JSONObject().apply {
                    put("role", "user")
                    put(
                        "content",
                        buildContentParts(
                            baseUrl = baseUrl,
                            apiKey = apiKey,
                            text = request.userText,
                            attachments = request.attachments,
                            callbacks = callbacks,
                        ),
                    )
                },
            )
            return turns
        }

        return buildContentParts(
            baseUrl = baseUrl,
            apiKey = apiKey,
            text = request.userText,
            attachments = request.attachments,
            callbacks = callbacks,
        )
    }

    private suspend fun buildContentParts(
        baseUrl: String,
        apiKey: String,
        text: String,
        attachments: List<AiAttachment>,
        callbacks: AiStreamCallbacks,
    ): JSONArray {
        val parts = JSONArray()
        for (att in attachments) {
            val file = File(att.localPath)
            if (!file.exists() || !file.isFile) continue
            when (att.kind) {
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
                AiAttachmentKind.IMAGE,
                AiAttachmentKind.DOCUMENT,
                AiAttachmentKind.AUDIO,
                AiAttachmentKind.VIDEO,
                -> {
                    val blockType = when (att.kind) {
                        AiAttachmentKind.IMAGE -> "image"
                        AiAttachmentKind.DOCUMENT -> "document"
                        AiAttachmentKind.AUDIO -> "audio"
                        AiAttachmentKind.VIDEO -> "video"
                        AiAttachmentKind.TEXT_FILE -> "text"
                    }
                    if (file.length() <= INLINE_MAX_BYTES) {
                        val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                        parts.put(
                            JSONObject().apply {
                                put("type", blockType)
                                put("data", b64)
                                put("mime_type", att.mimeType)
                            },
                        )
                    } else {
                        callbacks.onToolStatus("Lade ${att.fileName} hoch…")
                        val fileUri = uploadFileToGeminiFilesApi(
                            baseUrl = baseUrl,
                            apiKey = apiKey,
                            file = file,
                            mimeType = att.mimeType,
                        )
                        callbacks.onToolStatus(null)
                        parts.put(
                            JSONObject().apply {
                                put("type", blockType)
                                put("uri", fileUri)
                                put("mime_type", att.mimeType)
                            },
                        )
                    }
                }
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

    private fun uploadFileToGeminiFilesApi(
        baseUrl: String,
        apiKey: String,
        file: File,
        mimeType: String,
    ): String {
        val uploadBase = baseUrl
            .removeSuffix("/v1beta")
            .removeSuffix("/v1")
            .trimEnd('/')
        val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
        val url = URL("$uploadBase/upload/v1beta/files?key=$encodedKey")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 120_000
            doInput = true
            doOutput = true
            setFixedLengthStreamingMode(file.length())
            setRequestProperty("X-Goog-Upload-Protocol", "raw")
            setRequestProperty("X-Goog-Upload-File-Name", file.name)
            setRequestProperty("Content-Type", mimeType)
        }
        try {
            conn.outputStream.use { os ->
                file.inputStream().use { input ->
                    input.copyTo(os, bufferSize = 64 * 1024)
                }
                os.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException("Datei-Upload fehlgeschlagen ($code): $err")
            }
            val resp = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(resp)
            val uri = json.optJSONObject("file")?.optString("uri")
                ?.takeIf { it.isNotBlank() }
                ?: json.optString("uri").takeIf { it.isNotBlank() }
            return uri ?: throw IllegalStateException("Gemini Files API lieferte keine URI.")
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun executeStreamingTurn(
        context: Context,
        baseUrl: String,
        apiKey: String,
        requestBody: JSONObject,
        onImageDelta: (ByteArray, String) -> Unit,
        callbacks: AiStreamCallbacks,
    ): TurnResult {
        val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
        val url = URL("$baseUrl/interactions?key=$encodedKey")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 120_000
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Api-Revision", API_REVISION)
        }

        try {
            conn.outputStream.use { os ->
                os.write(requestBody.toString().toByteArray(Charsets.UTF_8))
                os.flush()
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errorBody = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val parsedMessage = runCatching {
                    JSONObject(errorBody).optJSONObject("error")?.optString("message")
                }.getOrNull()?.takeIf { it.isNotBlank() }
                throw IllegalStateException(parsedMessage ?: "Gemini-API-Fehler ($code).")
            }

            var interactionId: String? = null
            var status: String? = null
            val callsByIndex = mutableMapOf<Int, PendingFunctionCall>()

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
                        val eventType = eventObj.optString("event_type")

                        when (eventType) {
                            "interaction.created" -> {
                                eventObj.optJSONObject("interaction")?.optString("id")
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { interactionId = it }
                            }
                            "interaction.status_update" -> {
                                eventObj.optString("interaction_id")
                                    .takeIf { it.isNotBlank() }
                                    ?.let { interactionId = it }
                                eventObj.optString("status")
                                    .takeIf { it.isNotBlank() }
                                    ?.let { status = it }
                            }
                            "interaction.completed" -> {
                                val interaction = eventObj.optJSONObject("interaction")
                                interaction?.optString("id")
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { interactionId = it }
                                interaction?.optString("status")
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { status = it }
                            }
                            "step.start" -> {
                                val index = eventObj.optInt("index", -1)
                                val step = eventObj.optJSONObject("step") ?: continue
                                when (step.optString("type")) {
                                    "function_call" -> {
                                        val callId = step.optString("id")
                                        val callName = step.optString("name")
                                        val directArgs = step.optJSONObject("arguments")
                                            ?.takeIf { it.length() > 0 }
                                        if (index >= 0 && callId.isNotBlank() && callName.isNotBlank()) {
                                            callsByIndex[index] = PendingFunctionCall(
                                                id = callId,
                                                name = callName,
                                                directArguments = directArgs,
                                            )
                                        }
                                    }
                                    "thought" -> {
                                        val summary = step.optJSONArray("summary")
                                        if (summary != null) {
                                            for (i in 0 until summary.length()) {
                                                val part = summary.optJSONObject(i) ?: continue
                                                val t = part.optString("text")
                                                if (t.isNotEmpty()) callbacks.onThoughtDelta(t)
                                            }
                                        }
                                    }
                                    "code_execution_call" -> {
                                        val codeText = step.optJSONObject("arguments")?.optString("code").orEmpty()
                                        if (codeText.isNotBlank()) {
                                            callbacks.onToolStatus("Code wird ausgeführt…")
                                        }
                                    }
                                    "code_execution_result" -> {
                                        callbacks.onToolStatus(null)
                                        val resultStr = step.optString("result").take(260)
                                        if (resultStr.isNotBlank()) {
                                            callbacks.onToolCallTrace(
                                                ToolCallTrace(
                                                    name = "code_execution",
                                                    arguments = "{}",
                                                    resultPreview = resultStr,
                                                ),
                                            )
                                        }
                                    }
                                    "model_output" -> {
                                        val content = step.optJSONArray("content")
                                        if (content != null) {
                                            for (i in 0 until content.length()) {
                                                val part = content.optJSONObject(i) ?: continue
                                                when (part.optString("type")) {
                                                    "text" -> {
                                                        val t = part.optString("text")
                                                        if (t.isNotEmpty()) callbacks.onTextDelta(t)
                                                    }
                                                    "image" -> {
                                                        val b64 = part.optString("data")
                                                        val mime = part.optString("mime_type", "image/png")
                                                        if (b64.isNotBlank()) {
                                                            runCatching { Base64.decode(b64, Base64.DEFAULT) }
                                                                .getOrNull()
                                                                ?.let { onImageDelta(it, mime) }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            "step.delta" -> {
                                val index = eventObj.optInt("index", -1)
                                val delta = eventObj.optJSONObject("delta") ?: continue
                                when (delta.optString("type")) {
                                    "text" -> {
                                        val text = delta.optString("text")
                                        if (text.isNotEmpty()) callbacks.onTextDelta(text)
                                    }
                                    "image" -> {
                                        val b64 = delta.optString("data")
                                        val mime = delta.optString("mime_type", "image/png")
                                        if (b64.isNotBlank()) {
                                            runCatching { Base64.decode(b64, Base64.DEFAULT) }
                                                .getOrNull()
                                                ?.let { onImageDelta(it, mime) }
                                        }
                                    }
                                    "thought_summary", "thought" -> {
                                        val text = delta.optJSONObject("content")?.optString("text")
                                            ?.takeIf { it.isNotEmpty() }
                                            ?: delta.optString("text")
                                        if (text.isNotEmpty()) callbacks.onThoughtDelta(text)
                                    }
                                    "arguments_delta" -> {
                                        val argsObj = delta.optJSONObject("arguments")
                                        if (argsObj != null && argsObj.length() > 0) {
                                            callsByIndex[index]?.directArguments = argsObj
                                        } else {
                                            val argsDelta = delta.optString("arguments")
                                                .ifEmpty { delta.optString("arguments_delta") }
                                            if (argsDelta.isNotEmpty()) {
                                                callsByIndex[index]?.argsBuffer?.append(argsDelta)
                                            }
                                        }
                                    }
                                }
                            }
                            "error" -> {
                                val errMsg = eventObj.optJSONObject("error")?.optString("message")
                                    ?: eventObj.optString("message")
                                        .ifBlank { "Unbekannter Streaming-Fehler." }
                                throw IllegalStateException(errMsg)
                            }
                        }
                    }
                }
            }

            return TurnResult(
                interactionId = interactionId,
                status = status,
                functionCalls = callsByIndex.entries.sortedBy { it.key }.map { it.value },
            )
        } finally {
            conn.disconnect()
        }
    }
}
