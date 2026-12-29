package com.monolith.core.vfs

import android.content.Context
import android.content.SharedPreferences
import com.monolith.core.model.LocationType
import com.monolith.core.model.SyncConflictStrategy
import com.monolith.core.model.SyncFileEntry
import com.monolith.core.model.SyncRule
import com.monolith.core.model.SyncScheduleInterval
import com.monolith.core.model.locationTypeForPath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object SyncRuleStore {
    private const val PREFS_NAME = "monolith_sync_rules"
    private const val KEY_RULES_JSON = "sync_rules_json"
    private const val KEY_SNAPSHOT_PREFIX = "sync_snapshot_"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _rules = MutableStateFlow<List<SyncRule>>(emptyList())
    val rules: StateFlow<List<SyncRule>> = _rules.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            _rules.value = loadRules(sp)
        }
    }

    fun getRule(context: Context, ruleId: String): SyncRule? {
        init(context)
        return _rules.value.firstOrNull { it.id == ruleId }
    }

    fun upsertRule(context: Context, rule: SyncRule): SyncRule {
        init(context)
        val source = rule.sourcePath.trim()
        val target = rule.targetPath.trim()
        val normalized = rule.copy(
            id = rule.id.ifBlank { UUID.randomUUID().toString() },
            name = rule.name.trim().ifBlank { "Synchronisation" },
            sourcePath = source,
            targetPath = target,
            sourceLocationType = locationTypeForPath(source),
            targetLocationType = locationTypeForPath(target),
            deleteSourceAfterSync = if (rule.twoWay) false else rule.deleteSourceAfterSync,
            deleteMissing = if (!rule.twoWay && rule.deleteSourceAfterSync) false else rule.deleteMissing,
        )
        val current = _rules.value.toMutableList()
        val idx = current.indexOfFirst { it.id == normalized.id }
        if (idx >= 0) {
            current[idx] = normalized
        } else {
            current.add(normalized)
        }
        _rules.value = current
        saveRules(current)
        return normalized
    }

    fun updateRuleStatus(
        context: Context,
        ruleId: String,
        lastSyncMs: Long,
        summary: String,
        error: String = "",
    ) {
        init(context)
        val updated = _rules.value.map { rule ->
            if (rule.id == ruleId) {
                rule.copy(
                    lastSyncMs = lastSyncMs,
                    lastResultSummary = summary,
                    lastError = error,
                )
            } else {
                rule
            }
        }
        _rules.value = updated
        saveRules(updated)
    }

    fun removeRule(context: Context, ruleId: String) {
        init(context)
        val updated = _rules.value.filterNot { it.id == ruleId }
        _rules.value = updated
        saveRules(updated)
        prefs?.edit()?.remove(KEY_SNAPSHOT_PREFIX + ruleId)?.apply()
    }

    fun loadSnapshot(context: Context, ruleId: String): Map<String, SyncFileEntry> {
        init(context)
        val raw = prefs?.getString(KEY_SNAPSHOT_PREFIX + ruleId, null).orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, SyncFileEntry>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val rel = keys.next()
                val entry = obj.optJSONObject(rel) ?: continue
                result[rel] = SyncFileEntry(
                    relativePath = rel,
                    sizeBytes = entry.optLong("size", 0L),
                    lastModifiedMs = entry.optLong("mtime", 0L),
                    md5 = entry.optString("md5").ifBlank { null },
                )
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun saveSnapshot(context: Context, ruleId: String, snapshot: Map<String, SyncFileEntry>) {
        init(context)
        val obj = JSONObject()
        snapshot.forEach { (rel, entry) ->
            obj.put(
                rel,
                JSONObject().apply {
                    put("size", entry.sizeBytes)
                    put("mtime", entry.lastModifiedMs)
                    if (!entry.md5.isNullOrBlank()) {
                        put("md5", entry.md5)
                    }
                },
            )
        }
        prefs?.edit()?.putString(KEY_SNAPSHOT_PREFIX + ruleId, obj.toString())?.apply()
    }

    fun clearAll(context: Context) {
        init(context)
        prefs?.edit()?.clear()?.apply()
        _rules.value = emptyList()
    }

    private fun loadRules(sp: SharedPreferences): List<SyncRule> {
        val raw = sp.getString(KEY_RULES_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isEmpty()) continue

                    val hasNewSchema = obj.has("sourcePath") && obj.has("targetPath")
                    val sourcePath: String
                    val targetPath: String
                    val twoWay: Boolean
                    val conflict: SyncConflictStrategy

                    if (hasNewSchema) {
                        sourcePath = obj.optString("sourcePath").trim()
                        targetPath = obj.optString("targetPath").trim()
                        twoWay = obj.optBoolean("twoWay", false)
                        conflict = runCatching {
                            SyncConflictStrategy.valueOf(
                                obj.optString("conflictStrategy", SyncConflictStrategy.NEWEST_WINS.name),
                            )
                        }.getOrDefault(SyncConflictStrategy.NEWEST_WINS)
                    } else {
                        // Migration alter Regeln (localPath / remotePath / direction)
                        val legacyLocal = obj.optString("localPath").trim()
                        val legacyRemote = obj.optString("remotePath").trim()
                        val legacyDirection = obj.optString("direction", "UPLOAD_ONLY")
                        val isDownload = legacyDirection == "DOWNLOAD_ONLY"
                        sourcePath = if (isDownload) legacyRemote else legacyLocal
                        targetPath = if (isDownload) legacyLocal else legacyRemote
                        twoWay = legacyDirection == "TWO_WAY"
                        conflict = when (obj.optString("conflictStrategy", SyncConflictStrategy.NEWEST_WINS.name)) {
                            "LOCAL_WINS" -> if (isDownload) SyncConflictStrategy.TARGET_WINS else SyncConflictStrategy.SOURCE_WINS
                            "REMOTE_WINS" -> if (isDownload) SyncConflictStrategy.SOURCE_WINS else SyncConflictStrategy.TARGET_WINS
                            "SKIP" -> SyncConflictStrategy.SKIP
                            "SOURCE_WINS" -> SyncConflictStrategy.SOURCE_WINS
                            "TARGET_WINS" -> SyncConflictStrategy.TARGET_WINS
                            else -> SyncConflictStrategy.NEWEST_WINS
                        }
                    }

                    if (sourcePath.isEmpty() || targetPath.isEmpty()) continue
                    val schedule = runCatching {
                        SyncScheduleInterval.valueOf(obj.optString("scheduleInterval", SyncScheduleInterval.MANUAL.name))
                    }.getOrDefault(SyncScheduleInterval.MANUAL)
                    val sourceType = runCatching {
                        LocationType.valueOf(
                            obj.optString("sourceLocationType", locationTypeForPath(sourcePath).name),
                        )
                    }.getOrDefault(locationTypeForPath(sourcePath))
                    val targetType = runCatching {
                        LocationType.valueOf(
                            obj.optString("targetLocationType", locationTypeForPath(targetPath).name),
                        )
                    }.getOrDefault(locationTypeForPath(targetPath))

                    add(
                        SyncRule(
                            id = id,
                            name = obj.optString("name", "Synchronisation"),
                            sourcePath = sourcePath,
                            targetPath = targetPath,
                            sourceLocationType = sourceType,
                            targetLocationType = targetType,
                            twoWay = twoWay,
                            conflictStrategy = conflict,
                            deleteMissing = obj.optBoolean("deleteMissing", false),
                            deleteSourceAfterSync = if (twoWay) false else obj.optBoolean("deleteSourceAfterSync", false),
                            includeSubfolders = obj.optBoolean("includeSubfolders", true),
                            ignoreHidden = obj.optBoolean("ignoreHidden", true),
                            skipSmbHashCheck = obj.optBoolean("skipSmbHashCheck", false),
                            wifiOnly = obj.optBoolean("wifiOnly", true),
                            scheduleInterval = schedule,
                            enabled = obj.optBoolean("enabled", true),
                            lastSyncMs = obj.optLong("lastSyncMs", 0L),
                            lastResultSummary = obj.optString("lastResultSummary", ""),
                            lastError = obj.optString("lastError", ""),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRules(rules: List<SyncRule>) {
        val arr = JSONArray()
        rules.forEach { rule ->
            arr.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("name", rule.name)
                    put("sourcePath", rule.sourcePath)
                    put("targetPath", rule.targetPath)
                    put("sourceLocationType", rule.sourceLocationType.name)
                    put("targetLocationType", rule.targetLocationType.name)
                    put("twoWay", rule.twoWay)
                    put("conflictStrategy", rule.conflictStrategy.name)
                    put("deleteMissing", rule.deleteMissing)
                    put("deleteSourceAfterSync", rule.deleteSourceAfterSync)
                    put("includeSubfolders", rule.includeSubfolders)
                    put("ignoreHidden", rule.ignoreHidden)
                    put("skipSmbHashCheck", rule.skipSmbHashCheck)
                    put("wifiOnly", rule.wifiOnly)
                    put("scheduleInterval", rule.scheduleInterval.name)
                    put("enabled", rule.enabled)
                    put("lastSyncMs", rule.lastSyncMs)
                    put("lastResultSummary", rule.lastResultSummary)
                    put("lastError", rule.lastError)
                },
            )
        }
        prefs?.edit()?.putString(KEY_RULES_JSON, arr.toString())?.apply()
    }
}
