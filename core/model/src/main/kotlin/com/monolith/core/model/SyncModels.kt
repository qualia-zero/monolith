package com.monolith.core.model

fun locationTypeForPath(path: String): LocationType = when {
    path.startsWith("smb://") -> LocationType.SMB
    path.startsWith("gdrive://") -> LocationType.GOOGLE_DRIVE
    else -> LocationType.LOCAL
}

enum class SyncConflictStrategy {
    NEWEST_WINS,
    SOURCE_WINS,
    TARGET_WINS,
    SKIP,
}

enum class SyncScheduleInterval {
    MANUAL,
    HOURLY,
    EVERY_6_HOURS,
    DAILY,
}

data class SyncRule(
    val id: String,
    val name: String,
    val sourcePath: String,
    val targetPath: String,
    val sourceLocationType: LocationType = locationTypeForPath(sourcePath),
    val targetLocationType: LocationType = locationTypeForPath(targetPath),
    val twoWay: Boolean = false,
    val conflictStrategy: SyncConflictStrategy = SyncConflictStrategy.NEWEST_WINS,
    val deleteMissing: Boolean = false,
    val deleteSourceAfterSync: Boolean = false,
    val includeSubfolders: Boolean = true,
    val ignoreHidden: Boolean = true,
    val skipSmbHashCheck: Boolean = false,
    val wifiOnly: Boolean = true,
    val scheduleInterval: SyncScheduleInterval = SyncScheduleInterval.MANUAL,
    val enabled: Boolean = true,
    val lastSyncMs: Long = 0L,
    val lastResultSummary: String = "",
    val lastError: String = "",
)

data class SyncFileEntry(
    val relativePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val md5: String? = null,
)

enum class SyncActionType {
    COPY_TO_TARGET_NEW,
    COPY_TO_TARGET_UPDATE,
    COPY_TO_SOURCE_NEW,
    COPY_TO_SOURCE_UPDATE,
    MOVE_IN_TARGET,
    MOVE_IN_SOURCE,
    DELETE_SOURCE,
    DELETE_TARGET,
    CONFLICT_SKIP,
}

data class SyncPlanItem(
    val action: SyncActionType,
    val relativePath: String,
    val sizeBytes: Long,
    val fromRelativePath: String? = null,
    val deleteSourceAfterTransfer: Boolean = false,
    val reason: String = "",
)

data class SyncSummary(
    val copiedToTargetCount: Int = 0,
    val copiedToSourceCount: Int = 0,
    val movedCount: Int = 0,
    val deletedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val errorMessages: List<String> = emptyList(),
) {
    fun toDisplaySummary(): String {
        val parts = mutableListOf<String>()
        if (copiedToTargetCount > 0) parts.add("$copiedToTargetCount zum Ziel")
        if (copiedToSourceCount > 0) parts.add("$copiedToSourceCount zur Quelle")
        if (movedCount > 0) parts.add("$movedCount verschoben")
        if (deletedCount > 0) parts.add("$deletedCount gelöscht")
        if (skippedCount > 0) parts.add("$skippedCount übersprungen")
        if (failedCount > 0) parts.add("$failedCount fehlgeschlagen")
        return if (parts.isEmpty()) {
            "Bereits aktuell."
        } else {
            parts.joinToString(", ") + "."
        }
    }
}
