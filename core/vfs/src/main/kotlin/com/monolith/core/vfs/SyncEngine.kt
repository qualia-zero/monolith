package com.monolith.core.vfs

import android.content.Context
import com.monolith.core.model.LocationType
import com.monolith.core.model.SyncActionType
import com.monolith.core.model.SyncFileEntry
import com.monolith.core.model.SyncPlanItem
import com.monolith.core.model.SyncRule
import com.monolith.core.model.SyncSummary
import com.monolith.core.model.VfsNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class SyncPreviewResult(
    val items: List<SyncPlanItem>,
    val totalTransferBytes: Long,
)

class SyncEngine(private val context: Context) {

    private val driveProvider = GoogleDriveVfsProvider(context.applicationContext)
    private val smbProvider = SmbVfsProvider(context.applicationContext)

    private fun remoteProvider(rule: SyncRule): VfsProvider =
        if (rule.remoteLocationType == LocationType.SMB || rule.remotePath.startsWith("smb://")) {
            smbProvider
        } else {
            driveProvider
        }

    suspend fun preview(rule: SyncRule): Result<SyncPreviewResult> = withContext(Dispatchers.IO) {
        runCatching {
            val localDir = File(rule.localPath)
            if (!localDir.exists() || !localDir.isDirectory) {
                throw IllegalStateException("Lokaler Ordner existiert nicht: ${rule.localPath}")
            }
            val provider = remoteProvider(rule)
            val localFiles = scanLocalFiles(localDir, rule.includeSubfolders, rule.ignoreHidden)
            val remoteScan = scanRemoteFiles(provider, rule.remotePath, rule.includeSubfolders, rule.ignoreHidden)
            val snapshot = SyncRuleStore.loadSnapshot(context, rule.id)
            val plan = SyncDiffPlanner.plan(
                rule = rule,
                localFiles = localFiles,
                remoteFiles = remoteScan.entries,
                lastSnapshot = snapshot,
            )
            val totalBytes = plan.sumOf { item ->
                when (item.action) {
                    SyncActionType.UPLOAD_NEW,
                    SyncActionType.UPLOAD_UPDATE,
                    SyncActionType.DOWNLOAD_NEW,
                    SyncActionType.DOWNLOAD_UPDATE,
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
            val localDir = File(rule.localPath)
            if (!localDir.exists() || !localDir.isDirectory) {
                val msg = "Lokaler Ordner existiert nicht: ${rule.localPath}"
                SyncRuleStore.updateRuleStatus(context, rule.id, System.currentTimeMillis(), "", msg)
                return@withContext Result.failure(IllegalStateException(msg))
            }
            val provider = remoteProvider(rule)
            val isSmb = rule.remoteLocationType == LocationType.SMB || rule.remotePath.startsWith("smb://")
            onProgress?.invoke("Ordner werden verglichen…", 0L, 1L)

            val localFiles = scanLocalFiles(localDir, rule.includeSubfolders, rule.ignoreHidden)
            val remoteScan = scanRemoteFiles(provider, rule.remotePath, rule.includeSubfolders, rule.ignoreHidden)
            val snapshot = SyncRuleStore.loadSnapshot(context, rule.id)
            val plan = SyncDiffPlanner.plan(
                rule = rule,
                localFiles = localFiles,
                remoteFiles = remoteScan.entries,
                lastSnapshot = snapshot,
            )

            val requiredDownloadBytes = plan.sumOf { item ->
                when (item.action) {
                    SyncActionType.DOWNLOAD_NEW,
                    SyncActionType.DOWNLOAD_UPDATE,
                    -> item.sizeBytes.coerceAtLeast(0L)
                    else -> 0L
                }
            }
            ensureLocalFreeSpace(localDir, requiredDownloadBytes)

            val totalBytes = plan.sumOf { item ->
                when (item.action) {
                    SyncActionType.UPLOAD_NEW,
                    SyncActionType.UPLOAD_UPDATE,
                    SyncActionType.DOWNLOAD_NEW,
                    SyncActionType.DOWNLOAD_UPDATE,
                    -> item.sizeBytes.coerceAtLeast(1L)
                    else -> 0L
                }
            }.coerceAtLeast(1L)

            val remoteFolderCache = remoteScan.folderPaths.toMutableMap()
            val remoteNodeByRel = remoteScan.nodes.toMutableMap()

            var processedBytes = 0L
            var uploaded = 0
            var downloaded = 0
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
                        SyncActionType.UPLOAD_NEW, SyncActionType.UPLOAD_UPDATE -> {
                            val localFile = File(localDir, item.relativePath)
                            if (!localFile.isFile) {
                                throw IllegalStateException("Lokale Datei fehlt: ${item.relativePath}")
                            }
                            val relParent = item.relativePath.substringBeforeLast('/', "")
                            val targetFolderPath = ensureRemoteFolder(
                                provider = provider,
                                rootPath = rule.remotePath,
                                relParent = relParent,
                                folderCache = remoteFolderCache,
                            )
                            val existingRemote = remoteNodeByRel[item.relativePath]
                            val expectedSize = localFile.length()
                            var itemBytes = 0L
                            val callback: (VfsTransferUpdate) -> Unit = { upd ->
                                itemBytes += upd.bytesDelta
                                onProgress?.invoke(fileName, (processedBytes + itemBytes).coerceAtMost(totalBytes), totalBytes)
                            }
                            if (isSmb) {
                                smbProvider.uploadFile(
                                    localFile = localFile,
                                    targetFolderPath = targetFolderPath,
                                    onProgress = callback,
                                    overwrite = (item.action == SyncActionType.UPLOAD_UPDATE),
                                ).getOrThrow()
                            } else {
                                driveProvider.uploadFile(
                                    localFile = localFile,
                                    targetFolderPath = targetFolderPath,
                                    onProgress = callback,
                                ).getOrThrow()
                                if (item.action == SyncActionType.UPLOAD_UPDATE && existingRemote != null) {
                                    // Alte Version auf Drive erst nach bestätigtem Upload entfernen.
                                    val verified = verifyRemoteFileExistsWithSize(
                                        provider = driveProvider,
                                        targetFolderPath = targetFolderPath,
                                        fileName = localFile.name,
                                        expectedSize = expectedSize,
                                        excludePath = existingRemote.path,
                                    )
                                    if (!verified) {
                                        throw IllegalStateException("Upload nicht bestätigt, alte Version auf Drive behalten: ${item.relativePath}")
                                    }
                                    driveProvider.delete(listOf(existingRemote.path)).getOrThrow()
                                }
                            }
                            processedBytes += expectedSize.coerceAtLeast(1L)
                            uploaded++

                            if (item.deleteSourceAfterTransfer) {
                                val verified = verifyRemoteFileExistsWithSize(
                                    provider = provider,
                                    targetFolderPath = targetFolderPath,
                                    fileName = localFile.name,
                                    expectedSize = expectedSize,
                                )
                                if (verified && localFile.delete()) {
                                    deleted++
                                } else if (!verified) {
                                    throw IllegalStateException("Upload nicht bestätigt, Quelldatei behalten: ${item.relativePath}")
                                }
                            }
                        }

                        SyncActionType.DOWNLOAD_NEW, SyncActionType.DOWNLOAD_UPDATE -> {
                            val remoteNode = remoteNodeByRel[item.relativePath]
                                ?: throw IllegalStateException("Entfernte Datei fehlt: ${item.relativePath}")
                            val destFile = File(localDir, item.relativePath)
                            destFile.parentFile?.mkdirs()
                            val expectedSize = remoteNode.sizeBytes
                            var itemBytes = 0L
                            val callback: (VfsTransferUpdate) -> Unit = { upd ->
                                itemBytes += upd.bytesDelta
                                onProgress?.invoke(fileName, (processedBytes + itemBytes).coerceAtMost(totalBytes), totalBytes)
                            }
                            if (isSmb) {
                                smbProvider.downloadToFile(
                                    path = remoteNode.path,
                                    destFile = destFile,
                                    onProgress = callback,
                                    expectedSize = expectedSize,
                                ).getOrThrow()
                            } else {
                                driveProvider.downloadToFile(
                                    path = remoteNode.path,
                                    destFile = destFile,
                                    onProgress = callback,
                                    expectedSize = expectedSize,
                                ).getOrThrow()
                            }
                            if (remoteNode.lastModifiedMs > 0L) {
                                runCatching { destFile.setLastModified(remoteNode.lastModifiedMs) }
                            }
                            processedBytes += expectedSize.coerceAtLeast(1L)
                            downloaded++

                            if (item.deleteSourceAfterTransfer) {
                                val sizeMatches = destFile.isFile &&
                                    (expectedSize < 0L || destFile.length() == expectedSize)
                                if (sizeMatches) {
                                    provider.delete(listOf(remoteNode.path)).getOrThrow()
                                    deleted++
                                } else {
                                    throw IllegalStateException("Download nicht bestätigt, Quelldatei behalten: ${item.relativePath}")
                                }
                            }
                        }

                        SyncActionType.DELETE_LOCAL -> {
                            val localFile = File(localDir, item.relativePath)
                            if (localFile.exists() && localFile.delete()) {
                                deleted++
                            }
                        }

                        SyncActionType.DELETE_REMOTE -> {
                            val remoteNode = remoteNodeByRel[item.relativePath]
                            if (remoteNode != null) {
                                provider.delete(listOf(remoteNode.path)).getOrThrow()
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

            if (isSmb) {
                smbProvider.invalidateTree(rule.remotePath)
            } else {
                driveProvider.invalidatePaths(remoteFolderCache.values)
                driveProvider.invalidateCache(rule.remotePath)
            }

            val updatedLocal = scanLocalFiles(localDir, rule.includeSubfolders, rule.ignoreHidden)
            val updatedRemote = scanRemoteFiles(provider, rule.remotePath, rule.includeSubfolders, rule.ignoreHidden)
            val commonSnapshot = LinkedHashMap<String, SyncFileEntry>()
            updatedLocal.forEach { (rel, l) ->
                val r = updatedRemote.entries[rel]
                if (r != null && SyncDiffPlanner.filesMatch(l, r)) {
                    commonSnapshot[rel] = l
                }
            }
            SyncRuleStore.saveSnapshot(context, rule.id, commonSnapshot)

            val summary = SyncSummary(
                uploadedCount = uploaded,
                downloadedCount = downloaded,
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

    private suspend fun verifyRemoteFileExistsWithSize(
        provider: VfsProvider,
        targetFolderPath: String,
        fileName: String,
        expectedSize: Long,
        excludePath: String? = null,
    ): Boolean {
        val children = when (provider) {
            is GoogleDriveVfsProvider -> provider.list(targetFolderPath, showHidden = true, forceRefresh = true)
            is SmbVfsProvider -> provider.list(targetFolderPath, showHidden = true, forceRefresh = true)
            else -> provider.list(targetFolderPath, showHidden = true)
        }
        return children.any { node ->
            !node.isDirectory &&
                (excludePath == null || node.path != excludePath) &&
                node.name == fileName &&
                (expectedSize < 0L || node.sizeBytes == expectedSize)
        }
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

    private fun scanLocalFiles(
        rootDir: File,
        includeSubfolders: Boolean,
        ignoreHidden: Boolean,
    ): Map<String, SyncFileEntry> {
        val entries = LinkedHashMap<String, SyncFileEntry>()
        fun walk(dir: File, prefix: String) {
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (ignoreHidden && child.name.startsWith(".")) continue
                val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                if (child.isDirectory) {
                    if (includeSubfolders) walk(child, rel)
                } else if (child.isFile) {
                    entries[rel] = SyncFileEntry(
                        relativePath = rel,
                        sizeBytes = child.length(),
                        lastModifiedMs = child.lastModified(),
                    )
                }
            }
        }
        walk(rootDir, "")
        return entries
    }

    private data class RemoteScanResult(
        val entries: Map<String, SyncFileEntry>,
        val nodes: Map<String, VfsNode>,
        val folderPaths: Map<String, String>,
    )

    private suspend fun scanRemoteFiles(
        provider: VfsProvider,
        rootPath: String,
        includeSubfolders: Boolean,
        ignoreHidden: Boolean,
    ): RemoteScanResult {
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
                    entries[rel] = SyncFileEntry(
                        relativePath = rel,
                        sizeBytes = child.sizeBytes,
                        lastModifiedMs = child.lastModifiedMs,
                    )
                    nodes[rel] = child
                }
            }
        }

        walk(rootPath, "")
        return RemoteScanResult(entries, nodes, folderPaths)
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
