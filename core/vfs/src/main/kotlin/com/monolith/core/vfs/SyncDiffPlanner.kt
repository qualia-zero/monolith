package com.monolith.core.vfs

import com.monolith.core.model.SyncActionType
import com.monolith.core.model.SyncConflictStrategy
import com.monolith.core.model.SyncDirection
import com.monolith.core.model.SyncFileEntry
import com.monolith.core.model.SyncPlanItem
import com.monolith.core.model.SyncRule
import kotlin.math.abs

object SyncDiffPlanner {
    private const val TIMESTAMP_TOLERANCE_MS = 2_000L

    fun plan(
        rule: SyncRule,
        localFiles: Map<String, SyncFileEntry>,
        remoteFiles: Map<String, SyncFileEntry>,
        lastSnapshot: Map<String, SyncFileEntry> = emptyMap(),
    ): List<SyncPlanItem> {
        val filteredLocal = if (rule.ignoreHidden) {
            localFiles.filterKeys { !isHiddenRelativePath(it) }
        } else {
            localFiles
        }
        val filteredRemote = if (rule.ignoreHidden) {
            remoteFiles.filterKeys { !isHiddenRelativePath(it) }
        } else {
            remoteFiles
        }
        val allPaths = (filteredLocal.keys + filteredRemote.keys).sorted()
        val items = mutableListOf<SyncPlanItem>()

        when (rule.direction) {
            SyncDirection.UPLOAD_ONLY -> {
                val moveSource = rule.deleteSourceAfterSync
                for (path in allPaths) {
                    val local = filteredLocal[path]
                    val remote = filteredRemote[path]
                    when {
                        local != null && remote == null -> {
                            items.add(
                                SyncPlanItem(
                                    action = SyncActionType.UPLOAD_NEW,
                                    relativePath = path,
                                    sizeBytes = local.sizeBytes,
                                    deleteSourceAfterTransfer = moveSource,
                                    reason = if (moveSource) "Neue Datei wird hochgeladen und lokal entfernt." else "Neue lokale Datei.",
                                ),
                            )
                        }
                        local != null && remote != null -> {
                            if (filesMatch(local, remote)) {
                                if (moveSource) {
                                    if (canSafelyDeleteMatchingSource(local, remote)) {
                                        items.add(
                                            SyncPlanItem(
                                                action = SyncActionType.DELETE_LOCAL,
                                                relativePath = path,
                                                sizeBytes = local.sizeBytes,
                                                reason = "Bereits identisch im Ziel vorhanden.",
                                            ),
                                        )
                                    } else {
                                        items.add(
                                            SyncPlanItem(
                                                action = SyncActionType.CONFLICT_SKIP,
                                                relativePath = path,
                                                sizeBytes = local.sizeBytes,
                                                reason = "Zeitstempel fehlt, Quelle zur Sicherheit behalten.",
                                            ),
                                        )
                                    }
                                }
                            } else {
                                when (resolveConflictForUpload(rule.conflictStrategy, local, remote)) {
                                    ConflictDecision.USE_LOCAL -> items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.UPLOAD_UPDATE,
                                            relativePath = path,
                                            sizeBytes = local.sizeBytes,
                                            deleteSourceAfterTransfer = moveSource,
                                            reason = if (moveSource) "Ziel wird aktualisiert und Quelle entfernt." else "Lokale Version wird hochgeladen.",
                                        ),
                                    )
                                    ConflictDecision.SKIP -> items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.CONFLICT_SKIP,
                                            relativePath = path,
                                            sizeBytes = local.sizeBytes,
                                            reason = "Konflikt übersprungen.",
                                        ),
                                    )
                                    ConflictDecision.USE_REMOTE -> items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.CONFLICT_SKIP,
                                            relativePath = path,
                                            sizeBytes = remote.sizeBytes,
                                            reason = "Entfernte Version bleibt erhalten.",
                                        ),
                                    )
                                }
                            }
                        }
                        local == null && remote != null && rule.deleteMissing && !moveSource -> {
                            items.add(
                                SyncPlanItem(
                                    action = SyncActionType.DELETE_REMOTE,
                                    relativePath = path,
                                    sizeBytes = remote.sizeBytes,
                                    reason = "Fehlt im lokalen Quellordner.",
                                ),
                            )
                        }
                    }
                }
            }

            SyncDirection.DOWNLOAD_ONLY -> {
                val moveSource = rule.deleteSourceAfterSync
                for (path in allPaths) {
                    val local = filteredLocal[path]
                    val remote = filteredRemote[path]
                    when {
                        remote != null && local == null -> {
                            items.add(
                                SyncPlanItem(
                                    action = SyncActionType.DOWNLOAD_NEW,
                                    relativePath = path,
                                    sizeBytes = remote.sizeBytes,
                                    deleteSourceAfterTransfer = moveSource,
                                    reason = if (moveSource) "Neue Datei wird heruntergeladen und entfernt." else "Neue entfernte Datei.",
                                ),
                            )
                        }
                        remote != null && local != null -> {
                            if (filesMatch(local, remote)) {
                                if (moveSource) {
                                    if (canSafelyDeleteMatchingSource(local, remote)) {
                                        items.add(
                                            SyncPlanItem(
                                                action = SyncActionType.DELETE_REMOTE,
                                                relativePath = path,
                                                sizeBytes = remote.sizeBytes,
                                                reason = "Bereits identisch lokal vorhanden.",
                                            ),
                                        )
                                    } else {
                                        items.add(
                                            SyncPlanItem(
                                                action = SyncActionType.CONFLICT_SKIP,
                                                relativePath = path,
                                                sizeBytes = remote.sizeBytes,
                                                reason = "Zeitstempel fehlt, Quelle zur Sicherheit behalten.",
                                            ),
                                        )
                                    }
                                }
                            } else {
                                when (resolveConflictForDownload(rule.conflictStrategy, local, remote)) {
                                    ConflictDecision.USE_REMOTE -> items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.DOWNLOAD_UPDATE,
                                            relativePath = path,
                                            sizeBytes = remote.sizeBytes,
                                            deleteSourceAfterTransfer = moveSource,
                                            reason = if (moveSource) "Lokal wird aktualisiert und Quelle entfernt." else "Entfernte Version wird heruntergeladen.",
                                        ),
                                    )
                                    ConflictDecision.SKIP -> items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.CONFLICT_SKIP,
                                            relativePath = path,
                                            sizeBytes = remote.sizeBytes,
                                            reason = "Konflikt übersprungen.",
                                        ),
                                    )
                                    ConflictDecision.USE_LOCAL -> items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.CONFLICT_SKIP,
                                            relativePath = path,
                                            sizeBytes = local.sizeBytes,
                                            reason = "Lokale Version bleibt erhalten.",
                                        ),
                                    )
                                }
                            }
                        }
                        remote == null && local != null && rule.deleteMissing && !moveSource -> {
                            items.add(
                                SyncPlanItem(
                                    action = SyncActionType.DELETE_LOCAL,
                                    relativePath = path,
                                    sizeBytes = local.sizeBytes,
                                    reason = "Fehlt im entfernten Quellordner.",
                                ),
                            )
                        }
                    }
                }
            }

            SyncDirection.TWO_WAY -> {
                for (path in allPaths) {
                    val local = filteredLocal[path]
                    val remote = filteredRemote[path]
                    val prev = lastSnapshot[path]
                    when {
                        local != null && remote == null -> {
                            val wasSynced = prev != null
                            if (wasSynced && rule.deleteMissing && !hasChangedSince(local, prev)) {
                                items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.DELETE_LOCAL,
                                        relativePath = path,
                                        sizeBytes = local.sizeBytes,
                                        reason = "Wurde auf der Gegenseite gelöscht.",
                                    ),
                                )
                            } else {
                                items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.UPLOAD_NEW,
                                        relativePath = path,
                                        sizeBytes = local.sizeBytes,
                                        reason = "Neue lokale Datei.",
                                    ),
                                )
                            }
                        }
                        remote != null && local == null -> {
                            val wasSynced = prev != null
                            if (wasSynced && rule.deleteMissing && !hasChangedSince(remote, prev)) {
                                items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.DELETE_REMOTE,
                                        relativePath = path,
                                        sizeBytes = remote.sizeBytes,
                                        reason = "Wurde lokal gelöscht.",
                                    ),
                                )
                            } else {
                                items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.DOWNLOAD_NEW,
                                        relativePath = path,
                                        sizeBytes = remote.sizeBytes,
                                        reason = "Neue entfernte Datei.",
                                    ),
                                )
                            }
                        }
                        local != null && remote != null -> {
                            if (filesMatch(local, remote)) continue
                            val localChanged = prev == null || hasChangedSince(local, prev)
                            val remoteChanged = prev == null || hasChangedSince(remote, prev)
                            when {
                                localChanged && !remoteChanged -> items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.UPLOAD_UPDATE,
                                        relativePath = path,
                                        sizeBytes = local.sizeBytes,
                                        reason = "Lokal geändert.",
                                    ),
                                )
                                remoteChanged && !localChanged -> items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.DOWNLOAD_UPDATE,
                                        relativePath = path,
                                        sizeBytes = remote.sizeBytes,
                                        reason = "Auf der Gegenseite geändert.",
                                    ),
                                )
                                else -> when (resolveConflictTwoWay(rule.conflictStrategy, local, remote)) {
                                    ConflictDecision.USE_LOCAL -> items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.UPLOAD_UPDATE,
                                            relativePath = path,
                                            sizeBytes = local.sizeBytes,
                                            reason = "Konflikt zugunsten lokal gelöst.",
                                        ),
                                    )
                                    ConflictDecision.USE_REMOTE -> items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.DOWNLOAD_UPDATE,
                                            relativePath = path,
                                            sizeBytes = remote.sizeBytes,
                                            reason = "Konflikt zugunsten entfernt gelöst.",
                                        ),
                                    )
                                    ConflictDecision.SKIP -> items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.CONFLICT_SKIP,
                                            relativePath = path,
                                            sizeBytes = local.sizeBytes,
                                            reason = "Konflikt übersprungen.",
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        return items
    }

    fun filesMatch(a: SyncFileEntry, b: SyncFileEntry): Boolean {
        if (a.sizeBytes != b.sizeBytes) return false
        if (a.lastModifiedMs <= 0L || b.lastModifiedMs <= 0L) return true
        return abs(a.lastModifiedMs - b.lastModifiedMs) <= TIMESTAMP_TOLERANCE_MS
    }

    fun canSafelyDeleteMatchingSource(a: SyncFileEntry, b: SyncFileEntry): Boolean {
        if (a.sizeBytes != b.sizeBytes) return false
        if (a.lastModifiedMs <= 0L || b.lastModifiedMs <= 0L) return false
        return abs(a.lastModifiedMs - b.lastModifiedMs) <= TIMESTAMP_TOLERANCE_MS
    }

    private fun hasChangedSince(current: SyncFileEntry, previous: SyncFileEntry): Boolean =
        !filesMatch(current, previous)

    private fun isHiddenRelativePath(relPath: String): Boolean =
        relPath.split('/').any { it.startsWith(".") && it != "." && it != ".." }

    private enum class ConflictDecision {
        USE_LOCAL,
        USE_REMOTE,
        SKIP,
    }

    private fun resolveConflictForUpload(
        strategy: SyncConflictStrategy,
        local: SyncFileEntry,
        remote: SyncFileEntry,
    ): ConflictDecision = when (strategy) {
        SyncConflictStrategy.LOCAL_WINS -> ConflictDecision.USE_LOCAL
        SyncConflictStrategy.REMOTE_WINS -> ConflictDecision.USE_REMOTE
        SyncConflictStrategy.SKIP -> ConflictDecision.SKIP
        SyncConflictStrategy.NEWEST_WINS -> if (local.lastModifiedMs >= remote.lastModifiedMs) {
            ConflictDecision.USE_LOCAL
        } else {
            ConflictDecision.USE_REMOTE
        }
    }

    private fun resolveConflictForDownload(
        strategy: SyncConflictStrategy,
        local: SyncFileEntry,
        remote: SyncFileEntry,
    ): ConflictDecision = when (strategy) {
        SyncConflictStrategy.REMOTE_WINS -> ConflictDecision.USE_REMOTE
        SyncConflictStrategy.LOCAL_WINS -> ConflictDecision.USE_LOCAL
        SyncConflictStrategy.SKIP -> ConflictDecision.SKIP
        SyncConflictStrategy.NEWEST_WINS -> if (remote.lastModifiedMs >= local.lastModifiedMs) {
            ConflictDecision.USE_REMOTE
        } else {
            ConflictDecision.USE_LOCAL
        }
    }

    private fun resolveConflictTwoWay(
        strategy: SyncConflictStrategy,
        local: SyncFileEntry,
        remote: SyncFileEntry,
    ): ConflictDecision = when (strategy) {
        SyncConflictStrategy.LOCAL_WINS -> ConflictDecision.USE_LOCAL
        SyncConflictStrategy.REMOTE_WINS -> ConflictDecision.USE_REMOTE
        SyncConflictStrategy.SKIP -> ConflictDecision.SKIP
        SyncConflictStrategy.NEWEST_WINS -> if (local.lastModifiedMs >= remote.lastModifiedMs) {
            ConflictDecision.USE_LOCAL
        } else {
            ConflictDecision.USE_REMOTE
        }
    }
}
