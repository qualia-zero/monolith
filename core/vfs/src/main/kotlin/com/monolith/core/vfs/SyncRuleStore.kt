package com.monolith.core.vfs

import android.content.Context
import android.content.SharedPreferences
import com.monolith.core.model.LocationType
import com.monolith.core.model.SyncConflictStrategy
import com.monolith.core.model.SyncDirection
import com.monolith.core.model.SyncFileEntry
import com.monolith.core.model.SyncRule
import com.monolith.core.model.SyncScheduleInterval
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
        val normalized = rule.copy(
            id = rule.id.ifBlank { UUID.randomUUID().toString() },
            name = rule.name.trim().ifBlank { "Synchronisation" },
            deleteSourceAfterSync = if (rule.direction == SyncDirection.TWO_WAY) false else rule.deleteSourceAfterSync,
            deleteMissing = if (rule.direction != SyncDirection.TWO_WAY && rule.deleteSourceAfterSync) false else rule.deleteMissing,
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
                    val localPath = obj.optString("localPath").trim()
                    val remotePath = obj.optString("remotePath").trim()
                    if (id.isEmpty() || localPath.isEmpty() || remotePath.isEmpty()) continue
                    val locationType = runCatching {
                        LocationType.valueOf(obj.optString("remoteLocationType", LocationType.GOOGLE_DRIVE.name))
                    }.getOrDefault(LocationType.GOOGLE_DRIVE)
                    val direction = runCatching {
                        SyncDirection.valueOf(obj.optString("direction", SyncDirection.UPLOAD_ONLY.name))
                    }.getOrDefault(SyncDirection.UPLOAD_ONLY)
                    val conflict = runCatching {
                        SyncConflictStrategy.valueOf(obj.optString("conflictStrategy", SyncConflictStrategy.NEWEST_WINS.name))
                    }.getOrDefault(SyncConflictStrategy.NEWEST_WINS)
                    val schedule = runCatching {
                        SyncScheduleInterval.valueOf(obj.optString("scheduleInterval", SyncScheduleInterval.MANUAL.name))
                    }.getOrDefault(SyncScheduleInterval.MANUAL)
                    add(
                        SyncRule(
                            id = id,
                            name = obj.optString("name", "Synchronisation"),
                            localPath = localPath,
                            remotePath = remotePath,
                            remoteLocationType = locationType,
                            direction = direction,
                            conflictStrategy = conflict,
                            deleteMissing = obj.optBoolean("deleteMissing", false),
                            deleteSourceAfterSync = obj.optBoolean("deleteSourceAfterSync", false),
                            includeSubfolders = obj.optBoolean("includeSubfolders", true),
                            ignoreHidden = obj.optBoolean("ignoreHidden", true),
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
                    put("localPath", rule.localPath)
                    put("remotePath", rule.remotePath)
                    put("remoteLocationType", rule.remoteLocationType.name)
                    put("direction", rule.direction.name)
                    put("conflictStrategy", rule.conflictStrategy.name)
                    put("deleteMissing", rule.deleteMissing)
                    put("deleteSourceAfterSync", rule.deleteSourceAfterSync)
                    put("includeSubfolders", rule.includeSubfolders)
                    put("ignoreHidden", rule.ignoreHidden)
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
