package com.monolith.core.vfs

import com.monolith.core.model.SyncActionType
import com.monolith.core.model.SyncConflictStrategy
import com.monolith.core.model.SyncFileEntry
import com.monolith.core.model.SyncPlanItem
import com.monolith.core.model.SyncRule
import kotlin.math.abs

object SyncDiffPlanner {
    private const val TIMESTAMP_TOLERANCE_MS = 2_000L

    fun plan(
        rule: SyncRule,
        sourceFiles: Map<String, SyncFileEntry>,
        targetFiles: Map<String, SyncFileEntry>,
        lastSnapshot: Map<String, SyncFileEntry> = emptyMap(),
    ): List<SyncPlanItem> {
        val filteredSource = if (rule.ignoreHidden) {
            sourceFiles.filterKeys { !isHiddenRelativePath(it) }
        } else {
            sourceFiles
        }
        val filteredTarget = if (rule.ignoreHidden) {
            targetFiles.filterKeys { !isHiddenRelativePath(it) }
        } else {
            targetFiles
        }
        val allPaths = (filteredSource.keys + filteredTarget.keys).sorted()
        val items = mutableListOf<SyncPlanItem>()

        if (!rule.twoWay) {
            val moveSource = rule.deleteSourceAfterSync
            val targetMoves = if (!moveSource) {
                detectMoves(
                    addedPaths = allPaths.filter { filteredSource[it] != null && filteredTarget[it] == null },
                    addedEntries = filteredSource,
                    removedPaths = allPaths.filter { path ->
                        filteredSource[path] == null &&
                            filteredTarget[path] != null &&
                            (rule.deleteMissing || lastSnapshot.containsKey(path))
                    },
                    removedEntries = filteredTarget,
                )
            } else {
                emptyMap()
            }
            val consumedRemovedTargetPaths = targetMoves.values.toSet()

            for (path in allPaths) {
                val source = filteredSource[path]
                val target = filteredTarget[path]
                when {
                    source != null && target == null -> {
                        val movedFrom = targetMoves[path]
                        if (movedFrom != null) {
                            items.add(
                                SyncPlanItem(
                                    action = SyncActionType.MOVE_IN_TARGET,
                                    relativePath = path,
                                    fromRelativePath = movedFrom,
                                    sizeBytes = source.sizeBytes,
                                    reason = "Verschobene Datei wird im Ziel angepasst.",
                                ),
                            )
                        } else {
                            items.add(
                                SyncPlanItem(
                                    action = SyncActionType.COPY_TO_TARGET_NEW,
                                    relativePath = path,
                                    sizeBytes = source.sizeBytes,
                                    deleteSourceAfterTransfer = moveSource,
                                    reason = if (moveSource) {
                                        "Neue Datei wird übertragen und in der Quelle entfernt."
                                    } else {
                                        "Neue Datei in der Quelle."
                                    },
                                ),
                            )
                        }
                    }

                    source != null && target != null -> {
                        if (filesMatch(source, target)) {
                            if (moveSource) {
                                if (canSafelyDeleteMatchingSource(source, target)) {
                                    items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.DELETE_SOURCE,
                                            relativePath = path,
                                            sizeBytes = source.sizeBytes,
                                            reason = "Bereits identisch im Ziel vorhanden.",
                                        ),
                                    )
                                } else {
                                    items.add(
                                        SyncPlanItem(
                                            action = SyncActionType.CONFLICT_SKIP,
                                            relativePath = path,
                                            sizeBytes = source.sizeBytes,
                                            reason = "Zeitstempel fehlt, Quelle zur Sicherheit behalten.",
                                        ),
                                    )
                                }
                            }
                        } else {
                            when (resolveConflict(rule.conflictStrategy, source, target)) {
                                ConflictDecision.USE_SOURCE -> items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.COPY_TO_TARGET_UPDATE,
                                        relativePath = path,
                                        sizeBytes = source.sizeBytes,
                                        deleteSourceAfterTransfer = moveSource,
                                        reason = if (moveSource) {
                                            "Ziel wird aktualisiert und Quelle entfernt."
                                        } else {
                                            "Quellversion wird übernommen."
                                        },
                                    ),
                                )
                                ConflictDecision.SKIP -> items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.CONFLICT_SKIP,
                                        relativePath = path,
                                        sizeBytes = source.sizeBytes,
                                        reason = "Konflikt übersprungen.",
                                    ),
                                )
                                ConflictDecision.USE_TARGET -> items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.CONFLICT_SKIP,
                                        relativePath = path,
                                        sizeBytes = target.sizeBytes,
                                        reason = "Zielversion bleibt erhalten.",
                                    ),
                                )
                            }
                        }
                    }

                    source == null && target != null && rule.deleteMissing && !moveSource -> {
                        if (path !in consumedRemovedTargetPaths) {
                            items.add(
                                SyncPlanItem(
                                    action = SyncActionType.DELETE_TARGET,
                                    relativePath = path,
                                    sizeBytes = target.sizeBytes,
                                    reason = "Fehlt im Quellordner.",
                                ),
                            )
                        }
                    }
                }
            }
        } else {
            // Zwei-Wege: zunächst eindeutige Verschiebungen in Quelle und Ziel erkennen.
            val addedInSource = allPaths.filter { filteredSource[it] != null && filteredTarget[it] == null }
            val removedInSourceStillInTarget = allPaths.filter { path ->
                val target = filteredTarget[path]
                val prev = lastSnapshot[path]
                filteredSource[path] == null && target != null && prev != null && !hasChangedSince(target, prev)
            }
            val movesInTarget = detectMoves(
                addedPaths = addedInSource,
                addedEntries = filteredSource,
                removedPaths = removedInSourceStillInTarget,
                removedEntries = filteredTarget,
            )
            val consumedOldInTarget = movesInTarget.values.toSet()

            val addedInTarget = allPaths.filter { filteredTarget[it] != null && filteredSource[it] == null }
            val removedInTargetStillInSource = allPaths.filter { path ->
                val source = filteredSource[path]
                val prev = lastSnapshot[path]
                filteredTarget[path] == null && source != null && prev != null && !hasChangedSince(source, prev)
            }
            val movesInSource = detectMoves(
                addedPaths = addedInTarget,
                addedEntries = filteredTarget,
                removedPaths = removedInTargetStillInSource,
                removedEntries = filteredSource,
            )
            val consumedOldInSource = movesInSource.values.toSet()

            for (path in allPaths) {
                val source = filteredSource[path]
                val target = filteredTarget[path]
                val prev = lastSnapshot[path]
                when {
                    source != null && target == null -> {
                        if (path in consumedOldInSource) continue
                        val movedFrom = movesInTarget[path]
                        if (movedFrom != null) {
                            items.add(
                                SyncPlanItem(
                                    action = SyncActionType.MOVE_IN_TARGET,
                                    relativePath = path,
                                    fromRelativePath = movedFrom,
                                    sizeBytes = source.sizeBytes,
                                    reason = "In der Quelle verschoben.",
                                ),
                            )
                        } else {
                            val wasSynced = prev != null
                            if (wasSynced && rule.deleteMissing && !hasChangedSince(source, prev)) {
                                items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.DELETE_SOURCE,
                                        relativePath = path,
                                        sizeBytes = source.sizeBytes,
                                        reason = "Wurde im Ziel gelöscht.",
                                    ),
                                )
                            } else {
                                items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.COPY_TO_TARGET_NEW,
                                        relativePath = path,
                                        sizeBytes = source.sizeBytes,
                                        reason = "Neue Datei in der Quelle.",
                                    ),
                                )
                            }
                        }
                    }

                    target != null && source == null -> {
                        if (path in consumedOldInTarget) continue
                        val movedFrom = movesInSource[path]
                        if (movedFrom != null) {
                            items.add(
                                SyncPlanItem(
                                    action = SyncActionType.MOVE_IN_SOURCE,
                                    relativePath = path,
                                    fromRelativePath = movedFrom,
                                    sizeBytes = target.sizeBytes,
                                    reason = "Im Ziel verschoben.",
                                ),
                            )
                        } else {
                            val wasSynced = prev != null
                            if (wasSynced && rule.deleteMissing && !hasChangedSince(target, prev)) {
                                items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.DELETE_TARGET,
                                        relativePath = path,
                                        sizeBytes = target.sizeBytes,
                                        reason = "Wurde in der Quelle gelöscht.",
                                    ),
                                )
                            } else {
                                items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.COPY_TO_SOURCE_NEW,
                                        relativePath = path,
                                        sizeBytes = target.sizeBytes,
                                        reason = "Neue Datei im Ziel.",
                                    ),
                                )
                            }
                        }
                    }

                    source != null && target != null -> {
                        if (filesMatch(source, target)) continue
                        val sourceChanged = prev == null || hasChangedSince(source, prev)
                        val targetChanged = prev == null || hasChangedSince(target, prev)
                        when {
                            sourceChanged && !targetChanged -> items.add(
                                SyncPlanItem(
                                    action = SyncActionType.COPY_TO_TARGET_UPDATE,
                                    relativePath = path,
                                    sizeBytes = source.sizeBytes,
                                    reason = "In der Quelle geändert.",
                                ),
                            )
                            targetChanged && !sourceChanged -> items.add(
                                SyncPlanItem(
                                    action = SyncActionType.COPY_TO_SOURCE_UPDATE,
                                    relativePath = path,
                                    sizeBytes = target.sizeBytes,
                                    reason = "Im Ziel geändert.",
                                ),
                            )
                            else -> when (resolveConflict(rule.conflictStrategy, source, target)) {
                                ConflictDecision.USE_SOURCE -> items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.COPY_TO_TARGET_UPDATE,
                                        relativePath = path,
                                        sizeBytes = source.sizeBytes,
                                        reason = "Konflikt zugunsten Quelle gelöst.",
                                    ),
                                )
                                ConflictDecision.USE_TARGET -> items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.COPY_TO_SOURCE_UPDATE,
                                        relativePath = path,
                                        sizeBytes = target.sizeBytes,
                                        reason = "Konflikt zugunsten Ziel gelöst.",
                                    ),
                                )
                                ConflictDecision.SKIP -> items.add(
                                    SyncPlanItem(
                                        action = SyncActionType.CONFLICT_SKIP,
                                        relativePath = path,
                                        sizeBytes = source.sizeBytes,
                                        reason = "Konflikt übersprungen.",
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
        return items
    }

    /**
     * Ordnet eindeutige 1:1-Verschiebungen/Umbenennungen zu.
     * Gibt eine Map von `newRelativePath -> oldRelativePath` zurück.
     */
    private fun detectMoves(
        addedPaths: List<String>,
        addedEntries: Map<String, SyncFileEntry>,
        removedPaths: List<String>,
        removedEntries: Map<String, SyncFileEntry>,
    ): Map<String, String> {
        if (addedPaths.isEmpty() || removedPaths.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        val usedOld = mutableSetOf<String>()

        // Dateien mit gültigem MD5 oder gültiger Größe (> 0) und Zeitstempel (> 0) als verschoben erkennen.
        val validRemoved = removedPaths.filter { path ->
            val e = removedEntries[path] ?: return@filter false
            e.sizeBytes > 0L && (!e.md5.isNullOrBlank() || e.lastModifiedMs > 0L)
        }
        if (validRemoved.isEmpty()) return emptyMap()

        for (newPath in addedPaths) {
            val newEntry = addedEntries[newPath] ?: continue
            if (newEntry.sizeBytes <= 0L || (newEntry.md5.isNullOrBlank() && newEntry.lastModifiedMs <= 0L)) continue
            val newName = newPath.substringAfterLast('/')

            val matching = validRemoved.filter { oldPath ->
                oldPath !in usedOld &&
                    filesMatch(newEntry, removedEntries.getValue(oldPath))
            }
            if (matching.isEmpty()) continue

            // Bevorzuge identischen Dateinamen (Ordnerwechsel); nur zuordnen, wenn eindeutig 1:1.
            val sameNameMatches = matching.filter { it.substringAfterLast('/') == newName }
            val chosenOld = when {
                sameNameMatches.size == 1 -> sameNameMatches.first()
                matching.size == 1 -> matching.first()
                else -> null
            }
            if (chosenOld != null) {
                // Sicherstellen, dass kein weiterer neuer Kandidat exakt dieselbe alte Datei beansprucht.
                val competingNew = addedPaths.count { otherNew ->
                    val otherEntry = addedEntries[otherNew] ?: return@count false
                    otherEntry.sizeBytes > 0L &&
                        (!otherEntry.md5.isNullOrBlank() || otherEntry.lastModifiedMs > 0L) &&
                        filesMatch(otherEntry, removedEntries.getValue(chosenOld))
                }
                if (competingNew == 1) {
                    result[newPath] = chosenOld
                    usedOld.add(chosenOld)
                }
            }
        }
        return result
    }

    fun filesMatch(a: SyncFileEntry, b: SyncFileEntry): Boolean {
        if (a.sizeBytes != b.sizeBytes) return false
        if (!a.md5.isNullOrBlank() && !b.md5.isNullOrBlank()) {
            return a.md5.equals(b.md5, ignoreCase = true)
        }
        if (a.lastModifiedMs <= 0L || b.lastModifiedMs <= 0L) return true
        return abs(a.lastModifiedMs - b.lastModifiedMs) <= TIMESTAMP_TOLERANCE_MS
    }

    fun canSafelyDeleteMatchingSource(a: SyncFileEntry, b: SyncFileEntry): Boolean {
        if (a.sizeBytes != b.sizeBytes) return false
        if (!a.md5.isNullOrBlank() && !b.md5.isNullOrBlank()) {
            return a.md5.equals(b.md5, ignoreCase = true)
        }
        if (a.lastModifiedMs <= 0L || b.lastModifiedMs <= 0L) return false
        return abs(a.lastModifiedMs - b.lastModifiedMs) <= TIMESTAMP_TOLERANCE_MS
    }

    private fun hasChangedSince(current: SyncFileEntry, previous: SyncFileEntry): Boolean =
        !filesMatch(current, previous)

    private fun isHiddenRelativePath(relPath: String): Boolean =
        relPath.split('/').any { it.startsWith(".") && it != "." && it != ".." }

    private enum class ConflictDecision {
        USE_SOURCE,
        USE_TARGET,
        SKIP,
    }

    private fun resolveConflict(
        strategy: SyncConflictStrategy,
        source: SyncFileEntry,
        target: SyncFileEntry,
    ): ConflictDecision = when (strategy) {
        SyncConflictStrategy.SOURCE_WINS -> ConflictDecision.USE_SOURCE
        SyncConflictStrategy.TARGET_WINS -> ConflictDecision.USE_TARGET
        SyncConflictStrategy.SKIP -> ConflictDecision.SKIP
        SyncConflictStrategy.NEWEST_WINS -> if (source.lastModifiedMs >= target.lastModifiedMs) {
            ConflictDecision.USE_SOURCE
        } else {
            ConflictDecision.USE_TARGET
        }
    }
}
