package com.monolith.feature.explorer.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

enum class GeminiModelFamily(val label: String) {
    GEMINI("Gemini"),
    GEMMA("Gemma"),
    NANO_BANANA("Nano Banana"),
    AUDIO_SPEECH("Audio & Sprache"),
    OTHER("Sonstige"),
}

data class ThinkingLevelOption(
    val id: String,
    val label: String,
)

data class GeminiModelOption(
    val id: String,
    val label: String,
    val description: String = "",
    val family: GeminiModelFamily = GeminiModelFamily.GEMINI,
    val supportedThinkingLevels: List<ThinkingLevelOption> = emptyList(),
) {
    /** One level above the smallest supported level, or empty if thinking is unsupported. */
    val defaultThinkingLevel: String
        get() = supportedThinkingLevels.getOrElse(1) {
            supportedThinkingLevels.firstOrNull() ?: return ""
        }.id
}

data class ToolCallTrace(
    val name: String,
    val arguments: String,
    val resultPreview: String,
)

/**
 * Lightweight streaming client for the Gemini Interactions API (`v1beta/interactions`),
 * supporting multi-turn state via `previous_interaction_id`, thinking summaries, and explorer tools.
 */
object GeminiInteractionsClient {

    const val DEFAULT_MODEL = "gemini-4-hydrogen"
    const val DEFAULT_THINKING_LEVEL = "medium"
    const val CURRENT_DIR_PLACEHOLDER = "{current_dir}"

    private val LEGACY_DEFAULT_SYSTEM_PROMPT = """
        Du bist Monolith, ein hilfreicher Assistent im Monolith-Dateiexplorer (Android). Antworte auf Deutsch, klar und prägnant.
        Aktueller Ordner: $CURRENT_DIR_PLACEHOLDER
        Nutze deine Dateisystem-Tools (`list_directory`, `read_text_file`, `get_file_info`, `search_files`, `list_archive_contents`) nur bei Bedarf (z. B. `list_directory({"path": "$CURRENT_DIR_PLACEHOLDER/Download", "include_hidden": true})`). Unterordner öffnest du über `<dir>/<name>`.
    """.trimIndent()

    private const val ENV_SECTION_HEADER = "# Umgebung & Werkzeuge"

    val DEFAULT_ROLE_PROMPT = """
        Du bist Monolith, ein hilfreicher KI-Assistent in dieser Android-Dateiverwaltung. Antworte auf Deutsch, klar und prägnant.
    """.trimIndent()

    fun extractUserRolePrompt(storedPrompt: String): String {
        val trimmed = storedPrompt.trim()
        if (trimmed.isEmpty() || trimmed == LEGACY_DEFAULT_SYSTEM_PROMPT) return ""
        val withoutRoleHeader = trimmed.removePrefix("# Rolle & Verhalten").trim()
        val envIdx = withoutRoleHeader.indexOf(ENV_SECTION_HEADER)
        val rolePart = if (envIdx >= 0) {
            withoutRoleHeader.substring(0, envIdx).trim()
        } else {
            withoutRoleHeader
        }
        return if (rolePart == DEFAULT_ROLE_PROMPT) "" else rolePart
    }

    fun buildEnvironmentPrompt(
        writeToolsEnabled: Boolean = false,
        terminalEnabled: Boolean = false,
    ): String = buildString {
        appendLine("Aktueller Ordner: $CURRENT_DIR_PLACEHOLDER (relative Pfade erlaubt, Unterordner über `<ordner>/<name>`).")
        appendLine("Tools nur bei Bedarf per JSON aufrufen, z. B. `list_directory({\"path\": \"Download\", \"include_hidden\": true})`:")
        appendLine("- Lesen: `list_directory(path, include_hidden)`, `read_text_file(path, max_chars)`, `get_file_info(path)`, `search_files(query, directory)`, `list_archive_contents(path, password)`")
        if (writeToolsEnabled) {
            appendLine("- Schreiben (nur auf Wunsch): `write_text_file(path, content, append)`, `edit_text_file(path, old_text, new_text, replace_all)`, `create_directory(path)`, `move_or_rename_path(source_path, destination_path)`, `delete_path(path, recursive)`")
        }
        if (writeToolsEnabled && terminalEnabled) {
            appendLine("- Terminal (`/system/bin/sh`): `run_terminal_command(command, working_dir, timeout_sec)`")
        }
    }.trimEnd()

    fun buildDefaultSystemPrompt(
        writeToolsEnabled: Boolean = false,
        terminalEnabled: Boolean = false,
        customRolePrompt: String = "",
    ): String = buildString {
        val role = extractUserRolePrompt(customRolePrompt).ifBlank { DEFAULT_ROLE_PROMPT }
        appendLine(role)
        appendLine()
        append(buildEnvironmentPrompt(writeToolsEnabled = writeToolsEnabled, terminalEnabled = terminalEnabled))
    }

    val DEFAULT_SYSTEM_PROMPT: String = buildDefaultSystemPrompt()

    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val MODELS_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val API_REVISION = "2026-05-20"
    private const val MAX_TOOL_ROUNDS = 6

    val THINKING_MINIMAL = ThinkingLevelOption("minimal", "Minimal")
    val THINKING_LOW = ThinkingLevelOption("low", "Niedrig")
    val THINKING_MEDIUM = ThinkingLevelOption("medium", "Mittel")
    val THINKING_HIGH = ThinkingLevelOption("high", "Hoch")
    val THINKING_XHIGH = ThinkingLevelOption("xhigh", "Sehr hoch")

    val FALLBACK_GEMINI_MODELS: List<GeminiModelOption> = listOf(
        GeminiModelOption(
            id = "gemini-4-neon",
            label = "Gemini 4 Neon",
            supportedThinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH, THINKING_XHIGH),
        ),
        GeminiModelOption(
            id = "gemini-4-hydrogen",
            label = "Gemini 4 Hydrogen",
            supportedThinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH, THINKING_XHIGH),
        ),
        GeminiModelOption(
            id = "gemini-4-carbon",
            label = "Gemini 4 Carbon",
            supportedThinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
        ),
        GeminiModelOption(
            id = "gemini-4-argon",
            label = "Gemini 4 Argon",
            supportedThinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
        ),
        GeminiModelOption(
            id = "gemini-3.8-flash",
            label = "Gemini 3.8 Flash",
            supportedThinkingLevels = listOf(THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
        ),
        GeminiModelOption(
            id = "gemini-3.5-flash-lite",
            label = "Gemini 3.5 Flash-Lite",
            supportedThinkingLevels = listOf(THINKING_MINIMAL, THINKING_LOW, THINKING_MEDIUM, THINKING_HIGH),
        ),
    )

    private val EXCLUDED_MODEL_MARKERS = listOf(
        "embedding",
        "aqa",
        "tuning",
    )

    private val GEMINI_OTHER_SPECIALIZED_MARKERS = listOf(
        "robotics",
        "computer-use",
        "omni",
        "decision",
        "vision",
        "deep-research",
        "veo",
        "lyria",
        "genie",
        "learnlm",
    )

    private val GEMINI_VERSION_REGEX = Regex("""^gemini-(\d+)(?:\.(\d+))?""")
    private val DATED_OR_PREVIEW_REGEX = Regex("""-(?:\d{3,}|exp|preview|latest)(?:-|$)""")

    private val modelsCache = ConcurrentHashMap<String, List<GeminiModelOption>>()

    fun getCachedModels(apiKey: String): List<GeminiModelOption>? {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) return null
        return modelsCache[trimmed]?.takeIf { it.isNotEmpty() }
    }

    suspend fun fetchAvailableModels(
        apiKey: String,
        forceRefresh: Boolean = false,
    ): Result<List<GeminiModelOption>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmedKey = apiKey.trim()
            require(trimmedKey.isNotEmpty()) { "API-Key fehlt." }

            if (!forceRefresh) {
                modelsCache[trimmedKey]?.takeIf { it.isNotEmpty() }?.let { return@runCatching it }
            }

            val encodedKey = URLEncoder.encode(trimmedKey, "UTF-8")
            val pages = mutableListOf<String>()
            var pageToken: String? = null
            var pageCount = 0

            do {
                pageCount++
                val urlStr = buildString {
                    append("$MODELS_ENDPOINT?pageSize=1000&key=$encodedKey")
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
                throw IllegalStateException("Keine kompatiblen Gemini-Chat-Modelle gefunden.")
            }
            modelsCache[trimmedKey] = parsed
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
    )

    internal fun parseModelsResponse(pages: List<String>): List<GeminiModelOption> {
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
                    add(
                        RawModelDescriptor(
                            name = obj.optString("name").trim(),
                            baseModelId = obj.optString("baseModelId").trim(),
                            displayName = obj.optString("displayName").trim(),
                            description = obj.optString("description").trim(),
                            supportedGenerationMethods = methodList,
                            thinking = apiThinkingFlag,
                        ),
                    )
                }
            }
        }
        return filterAndSortModels(descriptors)
    }

    internal fun filterAndSortModels(descriptors: List<RawModelDescriptor>): List<GeminiModelOption> {
        val byId = LinkedHashMap<String, GeminiModelOption>()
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

            byId.putIfAbsent(
                id,
                GeminiModelOption(
                    id = id,
                    label = displayName,
                    description = item.description.trim(),
                    family = family,
                    supportedThinkingLevels = levels,
                ),
            )
        }

        return byId.values.sortedWith(
            compareBy<GeminiModelOption> { it.family.ordinal }
                .thenByDescending { modelVersionRank(it.id) }
                .thenBy { if (DATED_OR_PREVIEW_REGEX.containsMatchIn(it.id.lowercase())) 1 else 0 }
                .thenBy { it.label.lowercase() },
        )
    }

    internal fun classifyModelFamily(
        lowerId: String,
        lowerDisplay: String,
    ): GeminiModelFamily = when {
        lowerId.startsWith("gemma") || lowerDisplay.startsWith("gemma") ->
            GeminiModelFamily.GEMMA
        lowerId.contains("banana") ||
            lowerDisplay.contains("banana") ||
            lowerId.contains("image") ||
            lowerId.contains("imagen") ->
            GeminiModelFamily.NANO_BANANA
        lowerId.contains("tts") ||
            lowerId.contains("audio") ||
            lowerId.contains("live") ->
            GeminiModelFamily.AUDIO_SPEECH
        GEMINI_VERSION_REGEX.containsMatchIn(lowerId) &&
            GEMINI_OTHER_SPECIALIZED_MARKERS.none { lowerId.contains(it) } ->
            GeminiModelFamily.GEMINI
        else -> GeminiModelFamily.OTHER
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

    suspend fun sendMessage(
        apiKey: String,
        userMessage: String,
        previousInteractionId: String?,
        currentDirectory: String,
        model: String = DEFAULT_MODEL,
        thinkingLevel: String = DEFAULT_THINKING_LEVEL,
        systemPromptTemplate: String = DEFAULT_SYSTEM_PROMPT,
        writeToolsEnabled: Boolean = false,
        terminalEnabled: Boolean = false,
        onTextDelta: (String) -> Unit,
        onThoughtDelta: (String) -> Unit = {},
        onToolCallTrace: (ToolCallTrace) -> Unit = {},
        onToolStatus: (String?) -> Unit,
    ): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val resolvedPrompt = buildDefaultSystemPrompt(
                writeToolsEnabled = writeToolsEnabled,
                terminalEnabled = terminalEnabled,
                customRolePrompt = systemPromptTemplate,
            ).replace(CURRENT_DIR_PLACEHOLDER, currentDirectory)
            val toolDeclarations = ExplorerAiTools.toolDeclarationsJson(
                writeToolsEnabled = writeToolsEnabled,
                terminalEnabled = terminalEnabled,
            )

            var activePrevId = previousInteractionId
            var currentInput: Any = userMessage
            var round = 0

            while (round < MAX_TOOL_ROUNDS && currentCoroutineContext().isActive) {
                round++
                val body = JSONObject().apply {
                    put("model", model)
                    put("stream", true)
                    if (thinkingLevel.isNotBlank()) {
                        put(
                            "generation_config",
                            JSONObject().apply {
                                put("thinking_level", thinkingLevel)
                                put("thinking_summaries", "auto")
                            },
                        )
                    }
                    put("tools", toolDeclarations)
                    if (activePrevId == null) {
                        put("system_instruction", resolvedPrompt)
                    } else {
                        put("previous_interaction_id", activePrevId)
                    }
                    put("input", currentInput)
                }

                val turn = executeStreamingTurn(
                    apiKey = apiKey,
                    requestBody = body,
                    onTextDelta = onTextDelta,
                    onThoughtDelta = onThoughtDelta,
                )

                if (turn.interactionId != null) {
                    activePrevId = turn.interactionId
                }

                if (turn.functionCalls.isEmpty()) {
                    onToolStatus(null)
                    return@runCatching activePrevId
                }

                val toolResults = JSONArray()
                for (call in turn.functionCalls) {
                    onToolStatus("Tool: ${call.name}…")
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
                        currentDirectory = currentDirectory,
                        writeToolsEnabled = writeToolsEnabled,
                        terminalEnabled = terminalEnabled,
                    )

                    onToolCallTrace(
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

                onToolStatus(null)
                currentInput = toolResults
            }

            onToolStatus(null)
            activePrevId
        }
    }

    private suspend fun executeStreamingTurn(
        apiKey: String,
        requestBody: JSONObject,
        onTextDelta: (String) -> Unit,
        onThoughtDelta: (String) -> Unit,
    ): TurnResult {
        val encodedKey = URLEncoder.encode(apiKey.trim(), "UTF-8")
        val url = URL("$ENDPOINT?key=$encodedKey")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 90_000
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
                                val interaction = eventObj.optJSONObject("interaction")
                                interaction?.optString("id")?.takeIf { it.isNotBlank() }?.let {
                                    interactionId = it
                                }
                            }
                            "interaction.status_update" -> {
                                eventObj.optString("interaction_id").takeIf { it.isNotBlank() }?.let {
                                    interactionId = it
                                }
                                eventObj.optString("status").takeIf { it.isNotBlank() }?.let {
                                    status = it
                                }
                            }
                            "interaction.completed" -> {
                                val interaction = eventObj.optJSONObject("interaction")
                                interaction?.optString("id")?.takeIf { it.isNotBlank() }?.let {
                                    interactionId = it
                                }
                                interaction?.optString("status")?.takeIf { it.isNotBlank() }?.let {
                                    status = it
                                }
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
                                                if (t.isNotEmpty()) onThoughtDelta(t)
                                            }
                                        }
                                    }
                                    "model_output" -> {
                                        val content = step.optJSONArray("content")
                                        if (content != null) {
                                            for (i in 0 until content.length()) {
                                                val part = content.optJSONObject(i) ?: continue
                                                if (part.optString("type") == "text") {
                                                    val t = part.optString("text")
                                                    if (t.isNotEmpty()) onTextDelta(t)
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
                                        if (text.isNotEmpty()) {
                                            onTextDelta(text)
                                        }
                                    }
                                    "thought_summary", "thought" -> {
                                        val text = delta.optJSONObject("content")?.optString("text")
                                            ?.takeIf { it.isNotEmpty() }
                                            ?: delta.optString("text")
                                        if (text.isNotEmpty()) {
                                            onThoughtDelta(text)
                                        }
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
