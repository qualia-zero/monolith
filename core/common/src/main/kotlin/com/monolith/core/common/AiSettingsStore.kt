package com.monolith.core.common

import android.content.Context
import android.content.SharedPreferences
import com.monolith.core.model.AiProviderAccount
import com.monolith.core.model.AiProviderType
import com.monolith.core.model.AiSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object AiSettingsStore {
    private const val PREFS_NAME = "monolith_ai_settings"
    private const val ACCOUNTS_PREFS_NAME = "monolith_ai_accounts"
    private const val LEGACY_PREFS_NAME = "monolith_app_settings"
    private const val KEY_MIGRATED_V2 = "migrated_from_app_settings_v2"

    private const val KEY_ACCOUNTS = "ai_accounts"
    private const val KEY_ACTIVE_ACCOUNT_ID = "ai_active_account_id"
    private const val KEY_MODEL_ID = "ai_model_id"
    private const val KEY_THINKING_LEVEL = "ai_thinking_level"
    private const val KEY_INSTRUCTIONS = "ai_instructions"
    private const val KEY_READ_TOOLS = "ai_read_tools_enabled"
    private const val KEY_WRITE_TOOLS = "ai_write_tools_enabled"
    private const val KEY_TERMINAL = "ai_terminal_enabled"
    private const val KEY_WEB_SEARCH = "ai_web_search_enabled"
    private const val KEY_IMAGE_SEARCH = "ai_image_search_enabled"
    private const val KEY_URL_CONTEXT = "ai_url_context_enabled"
    private const val KEY_CODE_EXECUTION = "ai_code_execution_enabled"
    private const val KEY_IMAGE_ASPECT_RATIO = "ai_image_aspect_ratio"
    private const val KEY_IMAGE_SIZE = "ai_image_size"
    private const val KEY_IMAGE_INCLUDE_TEXT = "ai_image_include_text"
    private const val KEY_TEMPERATURE = "ai_temperature"
    private const val KEY_TOP_P = "ai_top_p"
    private const val KEY_MAX_OUTPUT_TOKENS = "ai_max_output_tokens"
    private const val KEY_SERVER_SIDE_HISTORY = "ai_server_side_history"

    private const val LEGACY_KEY_GEMINI_KEY = "gemini_api_key"
    private const val LEGACY_KEY_GEMINI_KEYS = "gemini_api_keys"
    private const val LEGACY_KEY_ACTIVE_GEMINI_ID = "active_gemini_api_key_id"
    private const val LEGACY_KEY_MODEL_ID = "ai_model_id"
    private const val LEGACY_KEY_THINKING_LEVEL = "ai_thinking_level"
    private const val LEGACY_KEY_SYSTEM_PROMPT = "ai_system_prompt"
    private const val LEGACY_KEY_WRITE_TOOLS = "ai_experimental_write_tools"
    private const val LEGACY_KEY_TERMINAL = "ai_experimental_terminal_access"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var accountsPrefs: SharedPreferences? = null

    private val _settings = MutableStateFlow(AiSettings())
    val settings: StateFlow<AiSettings> = _settings.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val appCtx = context.applicationContext
            val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val accSp = appCtx.getSharedPreferences(ACCOUNTS_PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            accountsPrefs = accSp
            if (!sp.getBoolean(KEY_MIGRATED_V2, false)) {
                val legacySp = appCtx.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
                val migrated = migrateFromLegacy(legacySp)
                _settings.value = migrated
                saveToPrefs(migrated)
                sp.edit().putBoolean(KEY_MIGRATED_V2, true).apply()
            } else {
                if (!accSp.contains(KEY_ACCOUNTS) && sp.contains(KEY_ACCOUNTS)) {
                    val raw = sp.getString(KEY_ACCOUNTS, null)
                    val encrypted = raw?.let {
                        if (SecureKeyStoreCipher.isEncrypted(it)) it else SecureKeyStoreCipher.encrypt(it)
                    }
                    accSp.edit()
                        .putString(KEY_ACCOUNTS, encrypted)
                        .putString(KEY_ACTIVE_ACCOUNT_ID, sp.getString(KEY_ACTIVE_ACCOUNT_ID, null))
                        .apply()
                    sp.edit()
                        .remove(KEY_ACCOUNTS)
                        .remove(KEY_ACTIVE_ACCOUNT_ID)
                        .apply()
                }
                val loaded = loadFromPrefs(sp, accSp)
                _settings.value = loaded
                val existingAccountsRaw = accSp.getString(KEY_ACCOUNTS, null)
                if (!existingAccountsRaw.isNullOrBlank() && !SecureKeyStoreCipher.isEncrypted(existingAccountsRaw)) {
                    saveToPrefs(loaded)
                }
            }
        }
    }

    fun update(transform: (AiSettings) -> AiSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        saveToPrefs(next)
    }

    fun addAccount(
        providerType: AiProviderType,
        label: String,
        apiKey: String,
        baseUrl: String = "",
        activate: Boolean = true,
    ) {
        val trimmedKey = apiKey.trim()
        val trimmedUrl = baseUrl.trim()
        if (trimmedKey.isEmpty() && trimmedUrl.isEmpty()) return
        update { current ->
            val cleanLabel = label.trim().ifEmpty { providerType.label }
            val entry = AiProviderAccount(
                id = UUID.randomUUID().toString(),
                providerType = providerType,
                label = cleanLabel,
                apiKey = trimmedKey,
                baseUrl = trimmedUrl,
            )
            current.copy(
                accounts = current.accounts + entry,
                activeAccountId = if (activate || current.activeAccountId == null) entry.id else current.activeAccountId,
                modelId = if (activate && current.activeAccount?.providerType != providerType) "" else current.modelId,
            )
        }
    }

    fun updateAccount(
        id: String,
        providerType: AiProviderType,
        label: String,
        apiKey: String,
        baseUrl: String,
    ) {
        update { current ->
            val updated = current.accounts.map { acc ->
                if (acc.id == id) {
                    acc.copy(
                        providerType = providerType,
                        label = label.trim().ifEmpty { providerType.label },
                        apiKey = apiKey.trim(),
                        baseUrl = baseUrl.trim(),
                    )
                } else {
                    acc
                }
            }
            current.copy(accounts = updated)
        }
    }

    fun selectAccount(id: String) {
        update { current ->
            val target = current.accounts.firstOrNull { it.id == id } ?: return@update current
            val providerChanged = current.activeAccount?.providerType != target.providerType
            current.copy(
                activeAccountId = target.id,
                modelId = if (providerChanged) "" else current.modelId,
                thinkingLevel = if (providerChanged) "" else current.thinkingLevel,
            )
        }
    }

    fun removeAccount(id: String) {
        update { current ->
            val remaining = current.accounts.filterNot { it.id == id }
            val nextActive = if (current.activeAccountId == id) {
                remaining.firstOrNull()
            } else {
                remaining.firstOrNull { it.id == current.activeAccountId } ?: remaining.firstOrNull()
            }
            val providerChanged = current.activeAccount?.providerType != nextActive?.providerType
            current.copy(
                accounts = remaining,
                activeAccountId = nextActive?.id,
                modelId = if (providerChanged) "" else current.modelId,
                thinkingLevel = if (providerChanged) "" else current.thinkingLevel,
            )
        }
    }

    fun resetAll() {
        val current = _settings.value
        val reset = AiSettings(
            accounts = current.accounts,
            activeAccountId = current.activeAccountId,
        )
        _settings.value = reset
        saveToPrefs(reset)
    }

    private fun migrateFromLegacy(legacySp: SharedPreferences): AiSettings {
        val legacyKey = legacySp.getString(LEGACY_KEY_GEMINI_KEY, "").orEmpty().trim()
        val legacyKeysRaw = legacySp.getString(LEGACY_KEY_GEMINI_KEYS, null)
        var legacyActiveId = legacySp.getString(LEGACY_KEY_ACTIVE_GEMINI_ID, null)

        val parsedLegacyAccounts = parseLegacyGeminiKeys(legacyKeysRaw)
        val accounts = if (parsedLegacyAccounts.isEmpty() && legacyKey.isNotEmpty()) {
            val id = UUID.randomUUID().toString()
            legacyActiveId = id
            listOf(
                AiProviderAccount(
                    id = id,
                    providerType = AiProviderType.GEMINI,
                    label = "Standard",
                    apiKey = legacyKey,
                ),
            )
        } else {
            if (legacyActiveId == null || parsedLegacyAccounts.none { it.id == legacyActiveId }) {
                legacyActiveId = parsedLegacyAccounts.firstOrNull()?.id
            }
            parsedLegacyAccounts
        }

        val writeTools = legacySp.getBoolean(LEGACY_KEY_WRITE_TOOLS, false)
        val terminal = writeTools && legacySp.getBoolean(LEGACY_KEY_TERMINAL, false)
        val legacyPrompt = legacySp.getString(LEGACY_KEY_SYSTEM_PROMPT, "").orEmpty().trim()
        val legacyModel = legacySp.getString(LEGACY_KEY_MODEL_ID, "").orEmpty().trim()
        val legacyThinking = legacySp.getString(LEGACY_KEY_THINKING_LEVEL, "").orEmpty().trim()

        return AiSettings(
            accounts = accounts,
            activeAccountId = legacyActiveId,
            modelId = legacyModel,
            thinkingLevel = legacyThinking,
            instructions = legacyPrompt,
            readToolsEnabled = writeTools || terminal,
            writeToolsEnabled = writeTools,
            terminalEnabled = terminal,
        )
    }

    private fun parseLegacyGeminiKeys(raw: String?): List<AiProviderAccount> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                    val label = obj.optString("label").ifBlank { "Key ${i + 1}" }
                    val key = obj.optString("key").trim()
                    if (key.isNotEmpty()) {
                        add(
                            AiProviderAccount(
                                id = id,
                                providerType = AiProviderType.GEMINI,
                                label = label,
                                apiKey = key,
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun loadFromPrefs(sp: SharedPreferences, accSp: SharedPreferences): AiSettings {
        val defaults = AiSettings()
        val decryptedAccounts = SecureKeyStoreCipher.decrypt(accSp.getString(KEY_ACCOUNTS, null))
        val accounts = parseAccountsJson(decryptedAccounts)
        var activeId = accSp.getString(KEY_ACTIVE_ACCOUNT_ID, null)
        if (activeId == null || accounts.none { it.id == activeId }) {
            activeId = accounts.firstOrNull()?.id
        }

        val readTools = sp.getBoolean(KEY_READ_TOOLS, defaults.readToolsEnabled)
        val writeTools = readTools && sp.getBoolean(KEY_WRITE_TOOLS, defaults.writeToolsEnabled)
        val terminal = writeTools && sp.getBoolean(KEY_TERMINAL, defaults.terminalEnabled)

        val temperature = if (sp.contains(KEY_TEMPERATURE)) sp.getFloat(KEY_TEMPERATURE, 0f) else null
        val topP = if (sp.contains(KEY_TOP_P)) sp.getFloat(KEY_TOP_P, 0f) else null
        val maxOutputTokens = if (sp.contains(KEY_MAX_OUTPUT_TOKENS)) {
            sp.getInt(KEY_MAX_OUTPUT_TOKENS, -1).takeIf { it >= 0 }
        } else {
            null
        }

        return AiSettings(
            accounts = accounts,
            activeAccountId = activeId,
            modelId = sp.getString(KEY_MODEL_ID, defaults.modelId).orEmpty(),
            thinkingLevel = sp.getString(KEY_THINKING_LEVEL, defaults.thinkingLevel).orEmpty(),
            instructions = sp.getString(KEY_INSTRUCTIONS, defaults.instructions).orEmpty(),
            readToolsEnabled = readTools,
            writeToolsEnabled = writeTools,
            terminalEnabled = terminal,
            webSearchEnabled = sp.getBoolean(KEY_WEB_SEARCH, defaults.webSearchEnabled),
            imageSearchEnabled = sp.getBoolean(KEY_IMAGE_SEARCH, defaults.imageSearchEnabled),
            urlContextEnabled = sp.getBoolean(KEY_URL_CONTEXT, defaults.urlContextEnabled),
            codeExecutionEnabled = sp.getBoolean(KEY_CODE_EXECUTION, defaults.codeExecutionEnabled),
            imageAspectRatio = sp.getString(KEY_IMAGE_ASPECT_RATIO, defaults.imageAspectRatio).orEmpty(),
            imageSize = sp.getString(KEY_IMAGE_SIZE, defaults.imageSize).orEmpty(),
            imageIncludeText = sp.getBoolean(KEY_IMAGE_INCLUDE_TEXT, defaults.imageIncludeText),
            temperature = temperature,
            topP = topP,
            maxOutputTokens = maxOutputTokens,
            serverSideHistory = sp.getBoolean(KEY_SERVER_SIDE_HISTORY, defaults.serverSideHistory),
        )
    }

    private fun saveToPrefs(value: AiSettings) {
        val encryptedAccounts = SecureKeyStoreCipher.encrypt(serializeAccounts(value.accounts))
        accountsPrefs?.edit()
            ?.putString(KEY_ACCOUNTS, encryptedAccounts)
            ?.putString(KEY_ACTIVE_ACCOUNT_ID, value.activeAccountId)
            ?.apply()

        val editor = prefs?.edit() ?: return
        editor
            .putString(KEY_MODEL_ID, value.modelId)
            .putString(KEY_THINKING_LEVEL, value.thinkingLevel)
            .putString(KEY_INSTRUCTIONS, value.instructions)
            .putBoolean(KEY_READ_TOOLS, value.readToolsEnabled)
            .putBoolean(KEY_WRITE_TOOLS, value.readToolsEnabled && value.writeToolsEnabled)
            .putBoolean(KEY_TERMINAL, value.readToolsEnabled && value.writeToolsEnabled && value.terminalEnabled)
            .putBoolean(KEY_WEB_SEARCH, value.webSearchEnabled)
            .putBoolean(KEY_IMAGE_SEARCH, value.imageSearchEnabled)
            .putBoolean(KEY_URL_CONTEXT, value.urlContextEnabled)
            .putBoolean(KEY_CODE_EXECUTION, value.codeExecutionEnabled)
            .putString(KEY_IMAGE_ASPECT_RATIO, value.imageAspectRatio)
            .putString(KEY_IMAGE_SIZE, value.imageSize)
            .putBoolean(KEY_IMAGE_INCLUDE_TEXT, value.imageIncludeText)
            .putBoolean(KEY_SERVER_SIDE_HISTORY, value.serverSideHistory)

        val temp = value.temperature
        if (temp != null) {
            editor.putFloat(KEY_TEMPERATURE, temp)
        } else {
            editor.remove(KEY_TEMPERATURE)
        }
        val topP = value.topP
        if (topP != null) {
            editor.putFloat(KEY_TOP_P, topP)
        } else {
            editor.remove(KEY_TOP_P)
        }
        val maxTokens = value.maxOutputTokens
        if (maxTokens != null && maxTokens >= 0) {
            editor.putInt(KEY_MAX_OUTPUT_TOKENS, maxTokens)
        } else {
            editor.remove(KEY_MAX_OUTPUT_TOKENS)
        }
        editor.apply()
    }

    fun serializeAccounts(accounts: List<AiProviderAccount>): String {
        val arr = JSONArray()
        accounts.forEach { acc ->
            arr.put(
                JSONObject().apply {
                    put("id", acc.id)
                    put("providerType", acc.providerType.name)
                    put("label", acc.label)
                    put("apiKey", acc.apiKey)
                    put("baseUrl", acc.baseUrl)
                },
            )
        }
        return arr.toString()
    }

    fun parseAccountsJson(raw: String?): List<AiProviderAccount> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                    val typeName = obj.optString("providerType")
                    val type = runCatching { AiProviderType.valueOf(typeName) }
                        .getOrDefault(AiProviderType.GEMINI)
                    val label = obj.optString("label").ifBlank { type.label }
                    val apiKey = obj.optString("apiKey").trim()
                    val baseUrl = obj.optString("baseUrl").trim()
                    if (apiKey.isNotEmpty() || baseUrl.isNotEmpty()) {
                        add(
                            AiProviderAccount(
                                id = id,
                                providerType = type,
                                label = label,
                                apiKey = apiKey,
                                baseUrl = baseUrl,
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}
