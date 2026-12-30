package com.monolith.core.common

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Settings
import android.security.advancedprotection.AdvancedProtectionManager
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

data class UpdateAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
)

data class AppUpdateRelease(
    val versionName: String,
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkAsset: UpdateAsset?,
)

sealed interface AppUpdateCheckResult {
    data class UpdateAvailable(val release: AppUpdateRelease) : AppUpdateCheckResult
    data class UpToDate(val currentVersion: String) : AppUpdateCheckResult
    data class Failed(val message: String) : AppUpdateCheckResult
}

data class UpdateDownloadProgress(
    val bytesDownloaded: Long,
    val totalBytes: Long,
)

data class DownloadedUpdateApk(
    val file: File?,
    val contentUri: Uri?,
    val fileName: String,
    val versionName: String,
    val displayPath: String,
    val inDownloads: Boolean,
) {
    val storedLocation: String
        get() = contentUri?.toString() ?: file?.absolutePath.orEmpty()
}

data class UpdateDownloadCompletion(
    val release: AppUpdateRelease,
    val result: Result<DownloadedUpdateApk>,
    val timestampMs: Long = System.currentTimeMillis(),
)

enum class InstallBlockReason {
    NONE,
    MISSING_PERMISSION,
    ADVANCED_PROTECTION,
    DEVICE_POLICY,
}

object AppUpdateManager {
    private const val REPO_LATEST_URL = "https://api.github.com/repos/qualia-zero/monolith/releases/latest"
    private const val UPDATES_SUBDIR = "updates"
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 20_000

    const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

    private val _latestDownloadCompletion = MutableStateFlow<UpdateDownloadCompletion?>(null)
    val latestDownloadCompletion: StateFlow<UpdateDownloadCompletion?> = _latestDownloadCompletion.asStateFlow()

    fun emitDownloadCompletion(release: AppUpdateRelease, result: Result<DownloadedUpdateApk>) {
        _latestDownloadCompletion.value = UpdateDownloadCompletion(
            release = release,
            result = result,
        )
    }

    fun clearDownloadCompletion() {
        _latestDownloadCompletion.value = null
    }

    fun getCurrentVersionName(context: Context): String {
        val info = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        return info?.versionName.orEmpty().ifBlank { "0.0.0" }
    }

    fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+').trim()

    fun parseVersionParts(raw: String): List<Int>? {
        val clean = normalizeVersion(raw)
        if (clean.isEmpty()) return null
        val parts = clean.split('.')
        val ints = parts.map { part -> part.toIntOrNull() ?: return null }
        return ints.ifEmpty { null }
    }

    fun isNewerVersion(candidate: String, current: String): Boolean {
        val candParts = parseVersionParts(candidate) ?: return false
        val currParts = parseVersionParts(current) ?: return false
        val maxLen = maxOf(candParts.size, currParts.size)
        for (i in 0 until maxLen) {
            val c = candParts.getOrElse(i) { 0 }
            val r = currParts.getOrElse(i) { 0 }
            if (c != r) return c > r
        }
        return false
    }

    fun selectBestApkAsset(
        assets: List<UpdateAsset>,
        packageName: String,
        versionName: String,
    ): UpdateAsset? {
        val apkAssets = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apkAssets.isEmpty()) return null
        val exactName = "${packageName}_${normalizeVersion(versionName)}.apk"
        return apkAssets.firstOrNull { it.name.equals(exactName, ignoreCase = true) }
            ?: apkAssets.firstOrNull { it.name.contains(packageName, ignoreCase = true) }
            ?: apkAssets.first()
    }

    suspend fun checkForUpdate(
        context: Context,
        currentVersionName: String = getCurrentVersionName(context),
    ): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val url = URL(REPO_LATEST_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Monolith-Android/$currentVersionName")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext AppUpdateCheckResult.Failed(
                    when (code) {
                        404 -> "Derzeit ist kein öffentliches Release verfügbar."
                        403, 429 -> "Das GitHub-Abfragelimit wurde erreicht. Bitte später erneut versuchen."
                        else -> "Update-Prüfung fehlgeschlagen (HTTP $code)."
                    },
                )
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val tagName = json.optString("tag_name").trim()
            val normalizedVersion = normalizeVersion(tagName)
            val title = json.optString("name").trim().ifBlank { "Monolith v$normalizedVersion" }
            val notes = json.optString("body").trim()
            val htmlUrl = json.optString("html_url").trim()
            val assetsArray = json.optJSONArray("assets")
            val parsedAssets = buildList {
                if (assetsArray != null) {
                    for (i in 0 until assetsArray.length()) {
                        val obj = assetsArray.optJSONObject(i) ?: continue
                        val name = obj.optString("name").trim()
                        val downloadUrl = obj.optString("browser_download_url").trim()
                        val size = obj.optLong("size", 0L)
                        if (name.isNotEmpty() && downloadUrl.isNotEmpty()) {
                            add(UpdateAsset(name = name, downloadUrl = downloadUrl, sizeBytes = size))
                        }
                    }
                }
            }
            val bestApk = selectBestApkAsset(parsedAssets, context.packageName, normalizedVersion)
            val release = AppUpdateRelease(
                versionName = normalizedVersion,
                tagName = tagName,
                title = title,
                releaseNotes = notes,
                htmlUrl = htmlUrl,
                apkAsset = bestApk,
            )
            if (isNewerVersion(normalizedVersion, currentVersionName)) {
                AppUpdateCheckResult.UpdateAvailable(release)
            } else {
                AppUpdateCheckResult.UpToDate(currentVersionName)
            }
        } catch (e: Exception) {
            AppUpdateCheckResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: "Keine Verbindung zu GitHub möglich.")
        } finally {
            conn?.disconnect()
        }
    }

    fun findExistingDownloadedApk(
        context: Context,
        release: AppUpdateRelease,
    ): DownloadedUpdateApk? {
        val asset = release.apkAsset ?: return null
        val expectedSize = asset.sizeBytes
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val directFile = File(downloadsDir, asset.name)
        if (directFile.isFile && (expectedSize <= 0L || directFile.length() == expectedSize)) {
            return DownloadedUpdateApk(
                file = directFile,
                contentUri = null,
                fileName = asset.name,
                versionName = release.versionName,
                displayPath = "Downloads/${asset.name}",
                inDownloads = true,
            )
        }
        AppSettingsStore.init(context)
        val saved = AppSettingsStore.settings.value
        val savedPath = saved.pendingUpdateApkPath
        if (savedPath.isNotBlank() && saved.pendingUpdateVersion == release.versionName) {
            if (savedPath.startsWith("content://")) {
                val uri = Uri.parse(savedPath)
                val size = queryContentSize(context, uri)
                if (size != null && (expectedSize <= 0L || size == expectedSize)) {
                    return DownloadedUpdateApk(
                        file = null,
                        contentUri = uri,
                        fileName = asset.name,
                        versionName = release.versionName,
                        displayPath = "Downloads/${asset.name}",
                        inDownloads = true,
                    )
                }
            } else {
                val savedFile = File(savedPath)
                if (savedFile.isFile && (expectedSize <= 0L || savedFile.length() == expectedSize)) {
                    val inDownloads = downloadsDir != null &&
                        savedFile.absolutePath.startsWith(downloadsDir.absolutePath)
                    return DownloadedUpdateApk(
                        file = savedFile,
                        contentUri = null,
                        fileName = asset.name,
                        versionName = release.versionName,
                        displayPath = if (inDownloads) "Downloads/${asset.name}" else savedFile.name,
                        inDownloads = inDownloads,
                    )
                }
            }
        }
        return null
    }

    suspend fun downloadUpdateApk(
        context: Context,
        release: AppUpdateRelease,
        onProgress: (UpdateDownloadProgress) -> Unit,
    ): Result<DownloadedUpdateApk> = withContext(Dispatchers.IO) {
        val asset = release.apkAsset
            ?: return@withContext Result.failure(IllegalStateException("Im Release wurde keine APK-Datei gefunden."))
        findExistingDownloadedApk(context, release)?.let { existing ->
            recordPendingUpdateApk(context, existing)
            val total = asset.sizeBytes.takeIf { it > 0L } ?: existing.file?.length() ?: 0L
            onProgress(UpdateDownloadProgress(bytesDownloaded = total, totalBytes = total))
            return@withContext Result.success(existing)
        }

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(asset.downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 30_000
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("User-Agent", "Monolith-Android/${getCurrentVersionName(context)}")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException("APK-Download fehlgeschlagen (HTTP $code)."),
                )
            }
            val totalBytes = asset.sizeBytes.takeIf { it > 0L }
                ?: conn.contentLengthLong.takeIf { it > 0L }
                ?: 0L

            val downloaded = conn.inputStream.use { input ->
                saveToPublicDownloadsFile(input, asset, release.versionName, totalBytes, onProgress)
                    ?: saveToMediaStoreDownloads(context, input, asset, release.versionName, totalBytes, onProgress)
                    ?: saveToCacheUpdates(context, input, asset, release.versionName, totalBytes, onProgress)
            } ?: return@withContext Result.failure(
                IllegalStateException("Die APK-Datei konnte nicht gespeichert werden."),
            )

            if (downloaded.file != null && asset.sizeBytes > 0L && downloaded.file.length() != asset.sizeBytes) {
                runCatching { downloaded.file.delete() }
                return@withContext Result.failure(
                    IllegalStateException("Die heruntergeladene APK-Datei ist unvollständig."),
                )
            }
            if (downloaded.contentUri != null && asset.sizeBytes > 0L) {
                val actualSize = queryContentSize(context, downloaded.contentUri)
                if (actualSize != null && actualSize != asset.sizeBytes) {
                    runCatching { context.contentResolver.delete(downloaded.contentUri, null, null) }
                    return@withContext Result.failure(
                        IllegalStateException("Die heruntergeladene APK-Datei ist unvollständig."),
                    )
                }
            }

            recordPendingUpdateApk(context, downloaded)
            val finalBytes = downloaded.file?.length()
                ?: downloaded.contentUri?.let { queryContentSize(context, it) }
                ?: asset.sizeBytes
            onProgress(UpdateDownloadProgress(finalBytes, asset.sizeBytes.coerceAtLeast(finalBytes)))
            Result.success(downloaded)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun copyStreamWithProgress(
        input: InputStream,
        output: java.io.OutputStream,
        totalBytes: Long,
        onProgress: (UpdateDownloadProgress) -> Unit,
    ): Long {
        var downloaded = 0L
        var lastEmitMs = 0L
        val buffer = ByteArray(32 * 1024)
        while (true) {
            coroutineContext.ensureActive()
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            downloaded += read
            val now = System.currentTimeMillis()
            if (now - lastEmitMs >= 100L || (totalBytes > 0L && downloaded >= totalBytes)) {
                lastEmitMs = now
                onProgress(UpdateDownloadProgress(downloaded, totalBytes))
            }
        }
        output.flush()
        return downloaded
    }

    private suspend fun saveToPublicDownloadsFile(
        input: InputStream,
        asset: UpdateAsset,
        versionName: String,
        totalBytes: Long,
        onProgress: (UpdateDownloadProgress) -> Unit,
    ): DownloadedUpdateApk? {
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            ?: return null
        val tempFile = File(downloadsDir, ".${asset.name}.tmp")
        val finalFile = File(downloadsDir, asset.name)
        return try {
            downloadsDir.mkdirs()
            if (tempFile.exists()) tempFile.delete()
            tempFile.outputStream().use { output ->
                copyStreamWithProgress(input, output, totalBytes, onProgress)
                runCatching { output.fd.sync() }
            }
            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            DownloadedUpdateApk(
                file = finalFile,
                contentUri = null,
                fileName = asset.name,
                versionName = versionName,
                displayPath = "Downloads/${asset.name}",
                inDownloads = true,
            )
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            runCatching { tempFile.delete() }
            throw e
        } catch (_: SecurityException) {
            runCatching { tempFile.delete() }
            null
        } catch (_: java.io.IOException) {
            runCatching { tempFile.delete() }
            null
        }
    }

    private suspend fun saveToMediaStoreDownloads(
        context: Context,
        input: InputStream,
        asset: UpdateAsset,
        versionName: String,
        totalBytes: Long,
        onProgress: (UpdateDownloadProgress) -> Unit,
    ): DownloadedUpdateApk? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, asset.name)
            put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = runCatching {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { output ->
                copyStreamWithProgress(input, output, totalBytes, onProgress)
            } ?: error("Konnte Zielstream nicht öffnen.")
            val doneValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            DownloadedUpdateApk(
                file = null,
                contentUri = uri,
                fileName = asset.name,
                versionName = versionName,
                displayPath = "Downloads/${asset.name}",
                inDownloads = true,
            )
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    private suspend fun saveToCacheUpdates(
        context: Context,
        input: InputStream,
        asset: UpdateAsset,
        versionName: String,
        totalBytes: Long,
        onProgress: (UpdateDownloadProgress) -> Unit,
    ): DownloadedUpdateApk {
        val updatesDir = File(context.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        val tempFile = File(updatesDir, "${asset.name}.tmp")
        val finalFile = File(updatesDir, asset.name)
        try {
            if (tempFile.exists()) tempFile.delete()
            tempFile.outputStream().use { output ->
                copyStreamWithProgress(input, output, totalBytes, onProgress)
                runCatching { output.fd.sync() }
            }
            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            return DownloadedUpdateApk(
                file = finalFile,
                contentUri = null,
                fileName = asset.name,
                versionName = versionName,
                displayPath = finalFile.name,
                inDownloads = false,
            )
        } catch (e: Exception) {
            runCatching { tempFile.delete() }
            throw e
        }
    }

    private fun recordPendingUpdateApk(context: Context, downloaded: DownloadedUpdateApk) {
        AppSettingsStore.init(context)
        val previousPath = AppSettingsStore.settings.value.pendingUpdateApkPath
        val nextPath = downloaded.storedLocation
        if (previousPath.isNotBlank() && previousPath != nextPath) {
            deleteStoredApk(context, previousPath)
        }
        AppSettingsStore.update {
            it.copy(
                pendingUpdateApkPath = nextPath,
                pendingUpdateVersion = downloaded.versionName,
            )
        }
    }

    fun cleanupInstalledUpdateApk(context: Context) {
        AppSettingsStore.init(context)
        val settings = AppSettingsStore.settings.value
        val pendingPath = settings.pendingUpdateApkPath
        val pendingVersion = settings.pendingUpdateVersion
        if (pendingPath.isNotBlank()) {
            val currentVersion = getCurrentVersionName(context)
            val alreadyInstalled = pendingVersion.isNotBlank() && !isNewerVersion(pendingVersion, currentVersion)
            val missing = if (pendingPath.startsWith("content://")) {
                queryContentSize(context, Uri.parse(pendingPath)) == null
            } else {
                !File(pendingPath).exists()
            }
            if (alreadyInstalled || missing) {
                if (alreadyInstalled) {
                    deleteStoredApk(context, pendingPath)
                }
                AppSettingsStore.update {
                    it.copy(
                        pendingUpdateApkPath = "",
                        pendingUpdateVersion = "",
                    )
                }
            }
        }
        val updatesDir = File(context.cacheDir, UPDATES_SUBDIR)
        if (updatesDir.isDirectory && pendingPath.isBlank()) {
            updatesDir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".apk", ignoreCase = true) || file.name.endsWith(".tmp", ignoreCase = true)) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    private fun deleteStoredApk(context: Context, storedLocation: String) {
        if (storedLocation.startsWith("content://")) {
            runCatching { context.contentResolver.delete(Uri.parse(storedLocation), null, null) }
        } else {
            runCatching {
                val file = File(storedLocation)
                if (file.exists()) file.delete()
            }
        }
    }

    private fun queryContentSize(context: Context, uri: Uri): Long? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    if (idx >= 0) cursor.getLong(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun isAdvancedProtectionEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        return runCatching {
            val manager = context.getSystemService(AdvancedProtectionManager::class.java)
            manager?.isAdvancedProtectionEnabled == true
        }.getOrDefault(false)
    }

    fun isUnknownSourcesRestrictedByPolicy(context: Context): Boolean {
        return runCatching {
            val userManager = context.getSystemService(UserManager::class.java) ?: return false
            userManager.hasUserRestriction(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    userManager.hasUserRestriction(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY))
        }.getOrDefault(false)
    }

    fun getInstallBlockReason(context: Context): InstallBlockReason {
        if (isAdvancedProtectionEnabled(context)) return InstallBlockReason.ADVANCED_PROTECTION
        if (isUnknownSourcesRestrictedByPolicy(context)) return InstallBlockReason.DEVICE_POLICY
        if (!canInstallPackages(context)) return InstallBlockReason.MISSING_PERMISSION
        return InstallBlockReason.NONE
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun installApk(context: Context, downloaded: DownloadedUpdateApk): Result<Unit> = runCatching {
        val uri = downloaded.contentUri ?: FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            downloaded.file ?: error("Keine APK-Datei vorhanden."),
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val candidates = context.packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != context.packageName }
        val installer = candidates.firstOrNull {
            it.activityInfo.packageName.contains("packageinstaller", ignoreCase = true)
        } ?: candidates.singleOrNull()
        if (installer != null) {
            intent.setClassName(installer.activityInfo.packageName, installer.activityInfo.name)
        }
        context.startActivity(intent)
    }
}
