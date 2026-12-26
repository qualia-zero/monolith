package com.monolith.core.model

enum class SyncDirection {
    UPLOAD_ONLY,
    DOWNLOAD_ONLY,
    TWO_WAY,
}

enum class SyncConflictStrategy {
    NEWEST_WINS,
    LOCAL_WINS,
    REMOTE_WINS,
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
    val localPath: String,
    val remotePath: String,
    val remoteLocationType: LocationType,
    val direction: SyncDirection = SyncDirection.UPLOAD_ONLY,
    val conflictStrategy: SyncConflictStrategy = SyncConflictStrategy.NEWEST_WINS,
    val deleteMissing: Boolean = false,
    val deleteSourceAfterSync: Boolean = false,
    val includeSubfolders: Boolean = true,
    val ignoreHidden: Boolean = true,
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
)

enum class SyncActionType {
    UPLOAD_NEW,
    UPLOAD_UPDATE,
    DOWNLOAD_NEW,
    DOWNLOAD_UPDATE,
    DELETE_LOCAL,
    DELETE_REMOTE,
    CONFLICT_SKIP,
}

data class SyncPlanItem(
    val action: SyncActionType,
    val relativePath: String,
    val sizeBytes: Long,
    val deleteSourceAfterTransfer: Boolean = false,
    val reason: String = "",
)

data class SyncSummary(
    val uploadedCount: Int = 0,
    val downloadedCount: Int = 0,
    val deletedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val errorMessages: List<String> = emptyList(),
) {
    fun toDisplaySummary(): String {
        val parts = mutableListOf<String>()
        if (uploadedCount > 0) parts.add("$uploadedCount hochgeladen")
        if (downloadedCount > 0) parts.add("$downloadedCount heruntergeladen")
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
