package com.monolith.core.common

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Persists last-opened timestamps for files so Explorer can sort by recently or least-recently opened.
 */
object FileAccessHistoryStore {

    private const val PREFS_NAME = "monolith_file_access_history"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _history = MutableStateFlow<Map<String, Long>>(emptyMap())
    val history: StateFlow<Map<String, Long>> = _history.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            val loaded = sp.all.mapNotNull { (key, value) ->
                (value as? Long)?.let { key to it }
            }.toMap()
            _history.value = loaded
        }
    }

    fun recordOpened(path: String, timestampMs: Long = System.currentTimeMillis()) {
        if (path.isBlank()) return
        _history.update { current ->
            current + (path to timestampMs)
        }
        prefs?.edit()?.putLong(path, timestampMs)?.apply()
    }

    fun getLastOpenedMs(path: String): Long = _history.value[path] ?: 0L

    fun clearAll() {
        _history.value = emptyMap()
        prefs?.edit()?.clear()?.apply()
    }
}
