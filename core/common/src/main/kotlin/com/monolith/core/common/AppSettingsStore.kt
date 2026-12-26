package com.monolith.core.common

import android.content.Context
import android.content.SharedPreferences
import com.monolith.core.model.AppSettings
import com.monolith.core.model.SortBy
import com.monolith.core.model.SortOrder
import com.monolith.core.model.ThemeMode
import com.monolith.core.model.ViewMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AppSettingsStore {
    private const val PREFS_NAME = "monolith_app_settings"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
    private const val KEY_HAPTIC_FOLDER_OPEN = "haptic_folder_open"
    private const val KEY_HAPTIC_PATH_CHIP_NAV = "haptic_path_chip_nav"
    private const val KEY_HAPTIC_MONOLITH_MENU = "haptic_monolith_menu_open"
    private const val KEY_HAPTIC_CORNER_MENU = "haptic_corner_menu_open"
    private const val KEY_HAPTIC_DRAG = "haptic_drag_lift"
    private const val KEY_HAPTIC_LAUNCH = "haptic_launch_item"
    private const val KEY_HAPTIC_PULL_REFRESH = "haptic_pull_refresh"
    private const val KEY_HAPTIC_SWITCH_TOGGLE = "haptic_switch_toggle"
    private const val KEY_EXPLORER_SORT_BY = "explorer_sort_by"
    private const val KEY_EXPLORER_SORT_ORDER = "explorer_sort_order"
    private const val KEY_EXPLORER_VIEW_MODE = "explorer_view_mode"
    private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
    private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
    private const val KEY_IGNORED_UPDATE_VERSION = "ignored_update_version"
    private const val KEY_PENDING_UPDATE_APK_PATH = "pending_update_apk_path"
    private const val KEY_PENDING_UPDATE_VERSION = "pending_update_version"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            _settings.value = loadFromPrefs(sp)
        }
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        saveToPrefs(next)
    }

    private fun loadFromPrefs(sp: SharedPreferences): AppSettings {
        val defaults = AppSettings()
        val themeName = sp.getString(KEY_THEME_MODE, defaults.themeMode.name)
        val themeMode = runCatching { ThemeMode.valueOf(themeName ?: defaults.themeMode.name) }
            .getOrDefault(defaults.themeMode)

        val explorerSortByName = sp.getString(KEY_EXPLORER_SORT_BY, defaults.explorerSortBy.name)
        val explorerSortBy = runCatching { SortBy.valueOf(explorerSortByName ?: defaults.explorerSortBy.name) }
            .getOrDefault(defaults.explorerSortBy)
        val explorerSortOrderName = sp.getString(KEY_EXPLORER_SORT_ORDER, defaults.explorerSortOrder.name)
        val explorerSortOrder = runCatching { SortOrder.valueOf(explorerSortOrderName ?: defaults.explorerSortOrder.name) }
            .getOrDefault(defaults.explorerSortOrder)
        val explorerViewModeName = sp.getString(KEY_EXPLORER_VIEW_MODE, defaults.explorerViewMode.name)
        val explorerViewMode = runCatching { ViewMode.valueOf(explorerViewModeName ?: defaults.explorerViewMode.name) }
            .getOrDefault(defaults.explorerViewMode)

        return AppSettings(
            themeMode = themeMode,
            hapticsEnabled = sp.getBoolean(KEY_HAPTICS_ENABLED, defaults.hapticsEnabled),
            hapticFolderOpen = sp.getBoolean(KEY_HAPTIC_FOLDER_OPEN, defaults.hapticsEnabled),
            hapticPathChipNav = sp.getBoolean(KEY_HAPTIC_PATH_CHIP_NAV, defaults.hapticPathChipNav),
            hapticMonolithMenuOpen = sp.getBoolean(KEY_HAPTIC_MONOLITH_MENU, defaults.hapticMonolithMenuOpen),
            hapticCornerMenuOpen = sp.getBoolean(KEY_HAPTIC_CORNER_MENU, defaults.hapticCornerMenuOpen),
            hapticDragLift = sp.getBoolean(KEY_HAPTIC_DRAG, defaults.hapticDragLift),
            hapticLaunchItem = sp.getBoolean(KEY_HAPTIC_LAUNCH, defaults.hapticLaunchItem),
            hapticPullRefresh = sp.getBoolean(KEY_HAPTIC_PULL_REFRESH, defaults.hapticPullRefresh),
            hapticSwitchToggle = sp.getBoolean(KEY_HAPTIC_SWITCH_TOGGLE, defaults.hapticSwitchToggle),
            explorerSortBy = explorerSortBy,
            explorerSortOrder = explorerSortOrder,
            explorerViewMode = explorerViewMode,
            autoCheckUpdates = sp.getBoolean(KEY_AUTO_CHECK_UPDATES, defaults.autoCheckUpdates),
            lastUpdateCheckMs = sp.getLong(KEY_LAST_UPDATE_CHECK_MS, defaults.lastUpdateCheckMs),
            ignoredUpdateVersion = sp.getString(KEY_IGNORED_UPDATE_VERSION, defaults.ignoredUpdateVersion).orEmpty(),
            pendingUpdateApkPath = sp.getString(KEY_PENDING_UPDATE_APK_PATH, defaults.pendingUpdateApkPath).orEmpty(),
            pendingUpdateVersion = sp.getString(KEY_PENDING_UPDATE_VERSION, defaults.pendingUpdateVersion).orEmpty(),
        )
    }

    private fun saveToPrefs(value: AppSettings) {
        prefs?.edit()
            ?.putString(KEY_THEME_MODE, value.themeMode.name)
            ?.putBoolean(KEY_HAPTICS_ENABLED, value.hapticsEnabled)
            ?.putBoolean(KEY_HAPTIC_FOLDER_OPEN, value.hapticFolderOpen)
            ?.putBoolean(KEY_HAPTIC_PATH_CHIP_NAV, value.hapticPathChipNav)
            ?.putBoolean(KEY_HAPTIC_MONOLITH_MENU, value.hapticMonolithMenuOpen)
            ?.putBoolean(KEY_HAPTIC_CORNER_MENU, value.hapticCornerMenuOpen)
            ?.putBoolean(KEY_HAPTIC_DRAG, value.hapticDragLift)
            ?.putBoolean(KEY_HAPTIC_LAUNCH, value.hapticLaunchItem)
            ?.putBoolean(KEY_HAPTIC_PULL_REFRESH, value.hapticPullRefresh)
            ?.putBoolean(KEY_HAPTIC_SWITCH_TOGGLE, value.hapticSwitchToggle)
            ?.putString(KEY_EXPLORER_SORT_BY, value.explorerSortBy.name)
            ?.putString(KEY_EXPLORER_SORT_ORDER, value.explorerSortOrder.name)
            ?.putString(KEY_EXPLORER_VIEW_MODE, value.explorerViewMode.name)
            ?.putBoolean(KEY_AUTO_CHECK_UPDATES, value.autoCheckUpdates)
            ?.putLong(KEY_LAST_UPDATE_CHECK_MS, value.lastUpdateCheckMs)
            ?.putString(KEY_IGNORED_UPDATE_VERSION, value.ignoredUpdateVersion)
            ?.putString(KEY_PENDING_UPDATE_APK_PATH, value.pendingUpdateApkPath)
            ?.putString(KEY_PENDING_UPDATE_VERSION, value.pendingUpdateVersion)
            ?.apply()
    }
}
