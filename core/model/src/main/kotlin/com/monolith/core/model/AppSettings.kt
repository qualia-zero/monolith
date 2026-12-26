package com.monolith.core.model

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    CYBER_PHOSPHOR,
    OBSIDIAN,
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val hapticsEnabled: Boolean = true,
    val hapticFolderOpen: Boolean = true,
    val hapticPathChipNav: Boolean = false,
    val hapticMonolithMenuOpen: Boolean = true,
    val hapticCornerMenuOpen: Boolean = false,
    val hapticDragLift: Boolean = true,
    val hapticLaunchItem: Boolean = false,
    val hapticPullRefresh: Boolean = false,
    val hapticSwitchToggle: Boolean = true,
    val explorerSortBy: SortBy = SortBy.NAME,
    val explorerSortOrder: SortOrder = SortOrder.ASCENDING,
    val explorerViewMode: ViewMode = ViewMode.LIST,
    val autoCheckUpdates: Boolean = true,
    val lastUpdateCheckMs: Long = 0L,
    val ignoredUpdateVersion: String = "",
    val pendingUpdateApkPath: String = "",
    val pendingUpdateVersion: String = "",
)

data class DefaultAppAssociation(
    val extension: String,
    val handlerId: String,
    val handlerLabel: String,
    val packageName: String? = null,
    val activityName: String? = null,
)
