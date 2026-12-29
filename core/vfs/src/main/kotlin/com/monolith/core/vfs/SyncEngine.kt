package com.monolith.core.vfs

import android.content.Context
import com.monolith.core.model.LocationType
import com.monolith.core.model.SyncActionType
import com.monolith.core.model.SyncFileEntry
import com.monolith.core.model.SyncPlanItem
import com.monolith.core.model.SyncRule
import com.monolith.core.model.SyncSummary
import com.monolith.core.model.VfsNode
import com.monolith.core.model.locationTypeForPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

data class SyncPreviewResult(
    val items: List<SyncPlanItem>,
    val totalTransferBytes: Long,
)

class SyncEngine(private val context: Context) {

    private val driveProvider = GoogleDriveVfsProvider(context.applicationContext)
    private val smbProvider = SmbVfsProvider(context.applicationContext)

    private fun remoteProviderFor(type: LocationType, path: String): VfsProvider =
        if (type == LocationType.SMB || path.startsWith("smb://")) {
            smbProvider
        } else {
            driveProvider
        }

    suspend fun preview(rule: SyncRule): Result<SyncPreviewResult> = withContext(Dispatchers.IO) {
        runCatching {
            val snapshot = SyncRuleStore.loadSnapshot(context, rule.id)
            val sourceType = locationTypeForPath(rule.sourcePath)
            val targetType = locationTypeForPath(rule.targetPath)
            val useHashes = !rule.skipSmbHashCheck || (sourceType != LocationType.SMB && targetType != LocationType.SMB)
            val sourceScan = scanSide(rule.sourcePath, rule.includeSubfolders, rule.ignoreHidden, "Quellordner", useHashes, snapshot)
            val targetScan = scanSide(rule.targetPath, rule.includeSubfolders, rule.ignoreHidden, "Zielordner", useHashes, snapshot)
            val plan = SyncDiffPlanner.plan(
                rule = rule,
                sourceFiles = sourceScan.entries,
                targetFiles = targetScan.entries,
                lastSnapshot = snapshot,
            )
            val totalBytes = plan.sumOf { item ->
                when (item.action) {
                    SyncActionType.COPY_TO_TARGET_NEW,
                    SyncActionType.COPY_TO_TARGET_UPDATE,
                    SyncActionType.COPY_TO_SOURCE_NEW,
                    SyncActionType.COPY_TO_SOURCE_UPDATE,
                    -> item.sizeBytes.coerceAtLeast(0L)
                    else -> 0L
                }
            }
            SyncPreviewResult(items = plan, totalTransferBytes = totalBytes)
        }
    }

    suspend fun runSync(
        rule: SyncRule,
        onProgress: ((currentItem: String, processedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): Result<SyncSummary> = withContext(Dispatchers.IO) {
        val mutex = ruleMutex(rule.id)
        if (!mutex.tryLock()) {
            return@withContext Result.failure(
                SyncAlreadyRunningException("Diese Synchronisation läuft bereits."),
            )
        }
        try {
            onProgress?.invoke("Ordner werden verglichen…", 0L, 1L)
            val sourceType = locationTypeForPath(rule.sourcePath)
            val targetType = locationTypeForPath(rule.targetPath)
            val useHashes = !rule.skipSmbHashCheck || (sourceType != LocationType.SMB && targetType != LocationType.SMB)
            val snapshot = SyncRuleStore.loadSnapshot(context, rule.id)

            val sourceScan = scanSide(rule.sourcePath, rule.includeSubfolders, rule.ignoreHidden, "Quellordner", useHashes, snapshot)
            val targetScan = scanSide(rule.targetPath, rule.includeSubfolders, rule.ignoreHidden, "Zielordner", useHashes, snapshot)
            val plan = SyncDiffPlanner.plan(
                rule = rule,
                sourceFiles = sourceScan.entries,
                targetFiles = targetScan.entries,
                lastSnapshot = snapshot,
            )

            // Freien Speicher für lokale Ziele/Quellen prüfen.
            if (targetType == LocationType.LOCAL) {
                val needed = plan.sumOf {
                    if (it.action == SyncActionType.COPY_TO_TARGET_NEW || it.action == SyncActionType.COPY_TO_TARGET_UPDATE) {
                        it.sizeBytes.coerceAtLeast(0L)
                    } else {
                        0L
                    }
                }
                ensureLocalFreeSpace(File(rule.targetPath), needed)
            }
            if (sourceType == LocationType.LOCAL) {
                val needed = plan.sumOf {
                    if (it.action == SyncActionType.COPY_TO_SOURCE_NEW || it.action == SyncActionType.COPY_TO_SOURCE_UPDATE) {
                        it.sizeBytes.coerceAtLeast(0L)
                    } else {
                        0L
                    }
                }
                ensureLocalFreeSpace(File(rule.sourcePath), needed)
            }

            val totalBytes = plan.sumOf { item ->
                when (item.action) {
                    SyncActionType.COPY_TO_TARGET_NEW,
                    SyncActionType.COPY_TO_TARGET_UPDATE,
                    SyncActionType.COPY_TO_SOURCE_NEW,
                    SyncActionType.COPY_TO_SOURCE_UPDATE,
                    -> item.sizeBytes.coerceAtLeast(1L)
                    else -> 0L
                }
            }.coerceAtLeast(1L)

            val sourceFolderCache = sourceScan.folderPaths.toMutableMap()
            val targetFolderCache = targetScan.folderPaths.toMutableMap()
            val sourceNodeByRel = sourceScan.nodes.toMutableMap()
            val targetNodeByRel = targetScan.nodes.toMutableMap()

            var processedBytes = 0L
            var copiedToTarget = 0
            var copiedToSource = 0
            var moved = 0
            var deleted = 0
            var skipped = 0
            var failed = 0
            val errors = mutableListOf<String>()

            for (item in plan) {
                currentCoroutineContext().ensureActive()
                val fileName = item.relativePath.substringAfterLast('/')
                onProgress?.invoke(fileName, processedBytes, totalBytes)

                val itemResult = runCatching {
                    when (item.action) {
                        SyncActionType.COPY_TO_TARGET_NEW,
                        SyncActionType.COPY_TO_TARGET_UPDATE,
                        -> {
                            val transferredSize = copyItem(
                                fromRoot = rule.sourcePath,
                                fromType = sourceType,
                                toRoot = rule.targetPath,
                                toType = targetType,
                                relativePath = item.relativePath,
                                isUpdate = item.action == SyncActionType.COPY_TO_TARGET_UPDATE,
                                fromNodes = sourceNodeByRel,
                                toNodes = targetNodeByRel,
                                toFolderCache = targetFolderCache,
                                deleteSourceAfterTransfer = item.deleteSourceAfterTransfer,
                                verifyHashBeforeDelete = useHashes,
                                onItemBytes = { delta ->
                                    onProgress?.invoke(
                                        fileName,
                                        (processedBytes + delta).coerceAtMost(totalBytes),
                                        totalBytes,
                                    )
                                },
                            )
                            processedBytes += transferredSize.coerceAtLeast(1L)
                            copiedToTarget++
                            if (item.deleteSourceAfterTransfer) deleted++
                        }

                        SyncActionType.COPY_TO_SOURCE_NEW,
                        SyncActionType.COPY_TO_SOURCE_UPDATE,
                        -> {
                            val transferredSize = copyItem(
                                fromRoot = rule.targetPath,
                                fromType = targetType,
                                toRoot = rule.sourcePath,
                                toType = sourceType,
                                relativePath = item.relativePath,
                                isUpdate = item.action == SyncActionType.COPY_TO_SOURCE_UPDATE,
                                fromNodes = targetNodeByRel,
                                toNodes = sourceNodeByRel,
                                toFolderCache = sourceFolderCache,
                                deleteSourceAfterTransfer = item.deleteSourceAfterTransfer,
                                verifyHashBeforeDelete = useHashes,
                                onItemBytes = { delta ->
                                    onProgress?.invoke(
                                        fileName,
                                        (processedBytes + delta).coerceAtMost(totalBytes),
                                        totalBytes,
                                    )
                                },
                            )
                            processedBytes += transferredSize.coerceAtLeast(1L)
                            copiedToSource++
                            if (item.deleteSourceAfterTransfer) deleted++
                        }

                        SyncActionType.MOVE_IN_TARGET -> {
                            val fromRel = item.fromRelativePath
                                ?: throw IllegalStateException("Alter Pfad fehlt: ${item.relativePath}")
                            moveItemInSide(
                                rootPath = rule.targetPath,
                                type = targetType,
                                fromRel = fromRel,
                                toRel = item.relativePath,
                                nodes = targetNodeByRel,
                                folderCache = targetFolderCache,
                            )
                            moved++
                        }

                        SyncActionType.MOVE_IN_SOURCE -> {
                            val fromRel = item.fromRelativePath
                                ?: throw IllegalStateException("Alter Pfad fehlt: ${item.relativePath}")
                            moveItemInSide(
                                rootPath = rule.sourcePath,
                                type = sourceType,
                                fromRel = fromRel,
                                toRel = item.relativePath,
                                nodes = sourceNodeByRel,
                                folderCache = sourceFolderCache,
                            )
                            moved++
                        }

                        SyncActionType.DELETE_SOURCE -> {
                            if (deleteItemInSide(rule.sourcePath, sourceType, item.relativePath, sourceNodeByRel)) {
                                deleted++
                            }
                        }

                        SyncActionType.DELETE_TARGET -> {
                            if (deleteItemInSide(rule.targetPath, targetType, item.relativePath, targetNodeByRel)) {
                                deleted++
                            }
                        }

                        SyncActionType.CONFLICT_SKIP -> {
                            skipped++
                        }
                    }
                }

                itemResult.onFailure { err ->
                    if (err is CancellationException) throw err
                    failed++
                    errors.add("${item.relativePath}: ${err.message ?: "Fehler."}")
                }
            }

            invalidateSide(rule.sourcePath, sourceType, sourceFolderCache.values)
            invalidateSide(rule.targetPath, targetType, targetFolderCache.values)

            val updatedSource = scanSide(rule.sourcePath, rule.includeSubfolders, rule.ignoreHidden, "Quellordner", useHashes, snapshot)
            val updatedTarget = scanSide(rule.targetPath, rule.includeSubfolders, rule.ignoreHidden, "Zielordner", useHashes, snapshot)
            val commonSnapshot = LinkedHashMap<String, SyncFileEntry>()
            updatedSource.entries.forEach { (rel, s) ->
                val t = updatedTarget.entries[rel]
                if (t != null && SyncDiffPlanner.filesMatch(s, t)) {
                    commonSnapshot[rel] = s
                }
            }
            SyncRuleStore.saveSnapshot(context, rule.id, commonSnapshot)

            val summary = SyncSummary(
                copiedToTargetCount = copiedToTarget,
                copiedToSourceCount = copiedToSource,
                movedCount = moved,
                deletedCount = deleted,
                skippedCount = skipped,
                failedCount = failed,
                errorMessages = errors,
            )
            onProgress?.invoke(summary.toDisplaySummary(), totalBytes, totalBytes)
            SyncRuleStore.updateRuleStatus(
                context = context,
                ruleId = rule.id,
                lastSyncMs = System.currentTimeMillis(),
                summary = summary.toDisplaySummary(),
                error = if (errors.isNotEmpty()) errors.first() else "",
            )
            Result.success(summary)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val msg = e.message ?: "Synchronisation fehlgeschlagen."
            SyncRuleStore.updateRuleStatus(context, rule.id, System.currentTimeMillis(), "", msg)
            Result.failure(e)
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun copyItem(
        fromRoot: String,
        fromType: LocationType,
        toRoot: String,
        toType: LocationType,
        relativePath: String,
        isUpdate: Boolean,
        fromNodes: MutableMap<String, VfsNode>,
        toNodes: MutableMap<String, VfsNode>,
        toFolderCache: MutableMap<String, String>,
        deleteSourceAfterTransfer: Boolean,
        verifyHashBeforeDelete: Boolean,
        onItemBytes: (Long) -> Unit,
    ): Long {
        var tempFile: File? = null
        try {
            val sourceLocalFile: File
            val expectedSize: Long
            val sourceLastModifiedMs: Long
            var expectedMd5: String? = null

            if (fromType == LocationType.LOCAL) {
                val f = File(fromRoot, relativePath)
                if (!f.isFile) throw IllegalStateException("Quelldatei fehlt: $relativePath")
                sourceLocalFile = f
                expectedSize = f.length()
                sourceLastModifiedMs = f.lastModified()
                if (verifyHashBeforeDelete && deleteSourceAfterTransfer) {
                    expectedMd5 = computeFileMd5(f)
                }
            } else {
                val fromProvider = remoteProviderFor(fromType, fromRoot)
                val remoteNode = fromNodes[relativePath]
                    ?: throw IllegalStateException("Quelldatei fehlt: $relativePath")
                expectedSize = remoteNode.sizeBytes
                sourceLastModifiedMs = remoteNode.lastModifiedMs
                expectedMd5 = remoteNode.md5Checksum

                if (toType == LocationType.LOCAL) {
                    val destFile = File(toRoot, relativePath)
                    destFile.parentFile?.mkdirs()
                    var itemBytes = 0L
                    val callback: (VfsTransferUpdate) -> Unit = { upd ->
                        itemBytes += upd.bytesDelta
                        onItemBytes(itemBytes)
                    }
                    when (fromProvider) {
                        is SmbVfsProvider -> fromProvider.downloadToFile(
                            path = remoteNode.path,
                            destFile = destFile,
                            onProgress = callback,
                            expectedSize = expectedSize,
                        ).getOrThrow()
                        is GoogleDriveVfsProvider -> fromProvider.downloadToFile(
                            path = remoteNode.path,
                            destFile = destFile,
                            onProgress = callback,
                            expectedSize = expectedSize,
                        ).getOrThrow()
                        else -> throw IllegalStateException("Unbekannter Quell-Provider.")
                    }
                    if (sourceLastModifiedMs > 0L) {
                        runCatching { destFile.setLastModified(sourceLastModifiedMs) }
                    }
                    if (deleteSourceAfterTransfer) {
                        val sizeMatches = destFile.isFile && (expectedSize < 0L || destFile.length() == expectedSize)
                        val hashMatches = if (verifyHashBeforeDelete && !expectedMd5.isNullOrBlank()) {
                            computeFileMd5(destFile).equals(expectedMd5, ignoreCase = true)
                        } else if (verifyHashBeforeDelete && fromType == LocationType.SMB) {
                            val remoteMd5 = fromProvider.openInputStream(remoteNode.path).use { computeStreamMd5(it) }
                            computeFileMd5(destFile).equals(remoteMd5, ignoreCase = true)
                        } else {
                            true
                        }
                        if (!sizeMatches || !hashMatches) {
                            throw IllegalStateException("Hash- oder Größenprüfung fehlgeschlagen, Quelldatei behalten: $relativePath")
                        }
                        fromProvider.delete(listOf(remoteNode.path)).getOrThrow()
                    }
                    return expectedSize.coerceAtLeast(0L)
                }

                // Remote -> Remote: über temporäre Cache-Datei streamen.
                val stagingDir = File(context.cacheDir, "sync_staging").apply { mkdirs() }
                val tmp = File(stagingDir, relativePath.substringAfterLast('/'))
                tempFile = tmp
                var downloadBytes = 0L
                val dlCallback: (VfsTransferUpdate) -> Unit = { upd ->
                    downloadBytes += upd.bytesDelta
                    onItemBytes(downloadBytes / 2L)
                }
                when (fromProvider) {
                    is SmbVfsProvider -> fromProvider.downloadToFile(remoteNode.path, tmp, dlCallback, expectedSize).getOrThrow()
                    is GoogleDriveVfsProvider -> fromProvider.downloadToFile(remoteNode.path, tmp, dlCallback, expectedSize).getOrThrow()
                    else -> throw IllegalStateException("Unbekannter Quell-Provider.")
                }
                sourceLocalFile = tmp
            }

            if (toType == LocationType.LOCAL) {
                val destFile = File(toRoot, relativePath)
                destFile.parentFile?.mkdirs()
                sourceLocalFile.copyTo(destFile, overwrite = true)
                if (sourceLastModifiedMs > 0L) {
                    runCatching { destFile.setLastModified(sourceLastModifiedMs) }
                }
                onItemBytes(expectedSize.coerceAtLeast(0L))
                if (deleteSourceAfterTransfer) {
                    val sizeMatches = destFile.isFile && destFile.length() == expectedSize
                    val hashMatches = if (verifyHashBeforeDelete) {
                        val srcHash = expectedMd5 ?: computeFileMd5(sourceLocalFile)
                        computeFileMd5(destFile).equals(srcHash, ignoreCase = true)
                    } else {
                        true
                    }
                    if (!sizeMatches || !hashMatches) {
                        throw IllegalStateException("Hash- oder Größenprüfung fehlgeschlagen, Quelldatei behalten: $relativePath")
                    }
                    if (!sourceLocalFile.delete()) {
                        throw IllegalStateException("Quelldatei konnte nicht gelöscht werden: $relativePath")
                    }
                }
                return expectedSize.coerceAtLeast(0L)
            }

            // Ziel ist Remote (SMB oder Google Drive).
            val toProvider = remoteProviderFor(toType, toRoot)
            val relParent = relativePath.substringBeforeLast('/', "")
            val targetFolderPath = ensureRemoteFolder(
                provider = toProvider,
                rootPath = toRoot,
                relParent = relParent,
                folderCache = toFolderCache,
            )
            val existingRemote = toNodes[relativePath]
            var uploadBytes = 0L
            val upCallback: (VfsTransferUpdate) -> Unit = { upd ->
                uploadBytes += upd.bytesDelta
                onItemBytes(if (tempFile != null) expectedSize / 2L + uploadBytes / 2L else uploadBytes)
            }
            when (toProvider) {
                is SmbVfsProvider -> toProvider.uploadFile(
                    localFile = sourceLocalFile,
                    targetFolderPath = targetFolderPath,
                    onProgress = upCallback,
                    overwrite = isUpdate,
                ).getOrThrow()
                is GoogleDriveVfsProvider -> {
                    toProvider.uploadFile(
                        localFile = sourceLocalFile,
                        targetFolderPath = targetFolderPath,
                        onProgress = upCallback,
                    ).getOrThrow()
                    if (isUpdate && existingRemote != null) {
                        val verified = verifyRemoteFileExistsWithSize(
                            provider = toProvider,
                            targetFolderPath = targetFolderPath,
                            fileName = sourceLocalFile.name,
                            expectedSize = sourceLocalFile.length(),
                            excludePath = existingRemote.path,
                        )
                        if (!verified) {
                            throw IllegalStateException("Upload nicht bestätigt, alte Version auf Drive behalten: $relativePath")
                        }
                        toProvider.delete(listOf(existingRemote.path)).getOrThrow()
                    }
                }
                else -> throw IllegalStateException("Unbekannter Ziel-Provider.")
            }

            if (deleteSourceAfterTransfer) {
                val srcHash = if (verifyHashBeforeDelete) {
                    expectedMd5 ?: computeFileMd5(sourceLocalFile)
                } else {
                    null
                }
                val verified = verifyRemoteFileExistsWithSize(
                    provider = toProvider,
                    targetFolderPath = targetFolderPath,
                    fileName = sourceLocalFile.name,
                    expectedSize = sourceLocalFile.length(),
                    expectedMd5 = srcHash,
                )
                if (!verified) {
                    throw IllegalStateException("Hash- oder Größenprüfung fehlgeschlagen, Quelldatei behalten: $relativePath")
                }
                if (fromType == LocationType.LOCAL) {
                    if (!sourceLocalFile.delete()) {
                        throw IllegalStateException("Quelldatei konnte nicht gelöscht werden: $relativePath")
                    }
                } else {
                    val fromProvider = remoteProviderFor(fromType, fromRoot)
                    val remoteNode = fromNodes[relativePath]
                    if (remoteNode != null) {
                        fromProvider.delete(listOf(remoteNode.path)).getOrThrow()
                    }
                }
            }
            return sourceLocalFile.length().coerceAtLeast(0L)
        } finally {
            tempFile?.delete()
        }
    }

    private suspend fun moveItemInSide(
        rootPath: String,
        type: LocationType,
        fromRel: String,
        toRel: String,
        nodes: MutableMap<String, VfsNode>,
        folderCache: MutableMap<String, String>,
    ) {
        if (type == LocationType.LOCAL) {
            val fromFile = File(rootPath, fromRel)
            val toFile = File(rootPath, toRel)
            if (!fromFile.exists()) {
                throw IllegalStateException("Datei zum Verschieben fehlt: $fromRel")
            }
            toFile.parentFile?.mkdirs()
            if (!fromFile.renameTo(toFile)) {
                fromFile.copyTo(toFile, overwrite = true)
                val mtime = fromFile.lastModified()
                if (mtime > 0L) runCatching { toFile.setLastModified(mtime) }
                fromFile.delete()
            }
            return
        }

        val provider = remoteProviderFor(type, rootPath)
        val existingNode = nodes[fromRel]
            ?: throw IllegalStateException("Datei zum Verschieben fehlt: $fromRel")
        val oldParent = fromRel.substringBeforeLast('/', "")
        val newParent = toRel.substringBeforeLast('/', "")
        val oldName = fromRel.substringAfterLast('/')
        val newName = toRel.substringAfterLast('/')

        val targetFolderPath = ensureRemoteFolder(
            provider = provider,
            rootPath = rootPath,
            relParent = newParent,
            folderCache = folderCache,
        )

        var currentPath = existingNode.path
        if (oldParent != newParent) {
            provider.move(listOf(currentPath), targetFolderPath).getOrThrow()
            val movedNode = listForceRefresh(provider, targetFolderPath)
                .firstOrNull { !it.isDirectory && it.name == oldName }
                ?: throw IllegalStateException("Verschobene Datei im Zielordner nicht gefunden: $toRel")
            currentPath = movedNode.path
        }
        if (oldName != newName) {
            provider.rename(currentPath, newName).getOrThrow()
            val renamedNode = listForceRefresh(provider, targetFolderPath)
                .firstOrNull { !it.isDirectory && it.name == newName }
            if (renamedNode != null) {
                nodes[toRel] = renamedNode
            }
        } else {
            nodes[toRel] = existingNode.copy(path = currentPath)
        }
        nodes.remove(fromRel)
    }

    private suspend fun deleteItemInSide(
        rootPath: String,
        type: LocationType,
        relativePath: String,
        nodes: MutableMap<String, VfsNode>,
    ): Boolean {
        if (type == LocationType.LOCAL) {
            val file = File(rootPath, relativePath)
            return file.exists() && file.delete()
        }
        val provider = remoteProviderFor(type, rootPath)
        val node = nodes[relativePath] ?: return false
        provider.delete(listOf(node.path)).getOrThrow()
        nodes.remove(relativePath)
        return true
    }

    private fun invalidateSide(rootPath: String, type: LocationType, cachedFolders: Collection<String>) {
        when (type) {
            LocationType.SMB -> smbProvider.invalidateTree(rootPath)
            LocationType.GOOGLE_DRIVE -> {
                driveProvider.invalidatePaths(cachedFolders)
                driveProvider.invalidateCache(rootPath)
            }
            LocationType.LOCAL -> Unit
            else -> Unit
        }
    }

    private suspend fun verifyRemoteFileExistsWithSize(
        provider: VfsProvider,
        targetFolderPath: String,
        fileName: String,
        expectedSize: Long,
        excludePath: String? = null,
        expectedMd5: String? = null,
    ): Boolean {
        val children = listForceRefresh(provider, targetFolderPath)
        val candidate = children.firstOrNull { node ->
            !node.isDirectory &&
                (excludePath == null || node.path != excludePath) &&
                node.name == fileName &&
                (expectedSize < 0L || node.sizeBytes == expectedSize)
        } ?: return false

        if (expectedMd5.isNullOrBlank()) return true
        val remoteHash = candidate.md5Checksum
        if (!remoteHash.isNullOrBlank()) {
            return remoteHash.equals(expectedMd5, ignoreCase = true)
        }
        // Kein API-Hash (z. B. SMB): Datei-Stream hashen, um vor dem Löschen sicherzugehen.
        return runCatching {
            val computed = provider.openInputStream(candidate.path).use { computeStreamMd5(it) }
            computed.equals(expectedMd5, ignoreCase = true)
        }.getOrDefault(false)
    }

    private suspend fun ensureRemoteFolder(
        provider: VfsProvider,
        rootPath: String,
        relParent: String,
        folderCache: MutableMap<String, String>,
    ): String {
        val normalized = relParent.trim('/')
        if (normalized.isEmpty()) return rootPath
        folderCache[normalized]?.let { return it }

        val segments = normalized.split('/').filter { it.isNotBlank() }
        var currentPath = rootPath
        var accRel = ""
        for (segment in segments) {
            accRel = if (accRel.isEmpty()) segment else "$accRel/$segment"
            val cached = folderCache[accRel]
            if (cached != null) {
                currentPath = cached
                continue
            }
            val existing = listForceRefresh(provider, currentPath)
                .firstOrNull { it.isDirectory && it.name == segment }
            if (existing != null) {
                currentPath = existing.path
                folderCache[accRel] = currentPath
            } else {
                provider.createDirectory(currentPath, segment).getOrThrow()
                val created = listForceRefresh(provider, currentPath)
                    .firstOrNull { it.isDirectory && it.name == segment }
                    ?: throw IllegalStateException("Ordner konnte nicht erstellt werden: $accRel")
                currentPath = created.path
                folderCache[accRel] = currentPath
            }
        }
        return currentPath
    }

    private suspend fun listForceRefresh(provider: VfsProvider, path: String): List<VfsNode> = when (provider) {
        is GoogleDriveVfsProvider -> provider.list(path, showHidden = true, forceRefresh = true)
        is SmbVfsProvider -> provider.list(path, showHidden = true, forceRefresh = true)
        else -> provider.list(path, showHidden = true)
    }

    private data class SideScanResult(
        val entries: Map<String, SyncFileEntry>,
        val nodes: Map<String, VfsNode>,
        val folderPaths: Map<String, String>,
    )

    private suspend fun scanSide(
        rootPath: String,
        includeSubfolders: Boolean,
        ignoreHidden: Boolean,
        label: String,
        computeHashes: Boolean,
        snapshot: Map<String, SyncFileEntry>,
    ): SideScanResult {
        val type = locationTypeForPath(rootPath)
        if (type == LocationType.LOCAL) {
            val dir = File(rootPath)
            if (!dir.exists() || !dir.isDirectory) {
                throw IllegalStateException("$label existiert nicht: $rootPath")
            }
            return SideScanResult(
                entries = scanLocalFiles(dir, includeSubfolders, ignoreHidden, computeHashes, snapshot),
                nodes = emptyMap(),
                folderPaths = emptyMap(),
            )
        }
        val provider = remoteProviderFor(type, rootPath)
        return scanRemoteFiles(provider, rootPath, includeSubfolders, ignoreHidden, computeHashes, snapshot)
    }

    private suspend fun scanLocalFiles(
        rootDir: File,
        includeSubfolders: Boolean,
        ignoreHidden: Boolean,
        computeHashes: Boolean,
        snapshot: Map<String, SyncFileEntry>,
    ): Map<String, SyncFileEntry> {
        val entries = LinkedHashMap<String, SyncFileEntry>()
        suspend fun walk(dir: File, prefix: String) {
            currentCoroutineContext().ensureActive()
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (ignoreHidden && child.name.startsWith(".")) continue
                val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                if (child.isDirectory) {
                    if (includeSubfolders) walk(child, rel)
                } else if (child.isFile) {
                    val size = child.length()
                    val mtime = child.lastModified()
                    val cached = snapshot[rel]
                    val md5 = if (!computeHashes) {
                        null
                    } else if (cached != null && !cached.md5.isNullOrBlank() && cached.sizeBytes == size && cached.lastModifiedMs == mtime) {
                        cached.md5
                    } else {
                        runCatching { computeFileMd5(child) }.getOrNull()
                    }
                    entries[rel] = SyncFileEntry(
                        relativePath = rel,
                        sizeBytes = size,
                        lastModifiedMs = mtime,
                        md5 = md5,
                    )
                }
            }
        }
        walk(rootDir, "")
        return entries
    }

    private suspend fun scanRemoteFiles(
        provider: VfsProvider,
        rootPath: String,
        includeSubfolders: Boolean,
        ignoreHidden: Boolean,
        computeHashes: Boolean,
        snapshot: Map<String, SyncFileEntry>,
    ): SideScanResult {
        val entries = LinkedHashMap<String, SyncFileEntry>()
        val nodes = LinkedHashMap<String, VfsNode>()
        val folderPaths = LinkedHashMap<String, String>()
        folderPaths[""] = rootPath

        suspend fun walk(folderPath: String, prefix: String) {
            currentCoroutineContext().ensureActive()
            val children = listForceRefresh(provider, folderPath)
            for (child in children) {
                if (ignoreHidden && child.name.startsWith(".")) continue
                val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                if (child.isDirectory) {
                    folderPaths[rel] = child.path
                    if (includeSubfolders) {
                        walk(child.path, rel)
                    }
                } else {
                    val cached = snapshot[rel]
                    val md5 = when {
                        !child.md5Checksum.isNullOrBlank() -> child.md5Checksum
                        !computeHashes -> null
                        cached != null && !cached.md5.isNullOrBlank() && cached.sizeBytes == child.sizeBytes && cached.lastModifiedMs == child.lastModifiedMs -> cached.md5
                        else -> runCatching {
                            provider.openInputStream(child.path).use { computeStreamMd5(it) }
                        }.getOrNull()
                    }
                    entries[rel] = SyncFileEntry(
                        relativePath = rel,
                        sizeBytes = child.sizeBytes,
                        lastModifiedMs = child.lastModifiedMs,
                        md5 = md5,
                    )
                    nodes[rel] = child
                }
            }
        }

        walk(rootPath, "")
        return SideScanResult(entries, nodes, folderPaths)
    }

    private suspend fun computeFileMd5(file: File): String =
        file.inputStream().use { computeStreamMd5(it) }

    private suspend fun computeStreamMd5(input: InputStream): String {
        val digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val ruleMutexes = ConcurrentHashMap<String, Mutex>()

        private fun ruleMutex(ruleId: String): Mutex =
            ruleMutexes.getOrPut(ruleId) { Mutex() }

        fun isRuleRunning(ruleId: String): Boolean =
            ruleMutexes[ruleId]?.isLocked == true
    }
}

class SyncAlreadyRunningException(message: String) : IllegalStateException(message)
