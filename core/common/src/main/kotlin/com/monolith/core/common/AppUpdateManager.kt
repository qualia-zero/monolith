package com.monolith.core.common

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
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

object AppUpdateManager {
    private const val REPO_LATEST_URL = "https://api.github.com/repos/qualia-zero/monolith/releases/latest"
    private const val UPDATES_SUBDIR = "updates"
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 20_000

    const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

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

    suspend fun downloadUpdateApk(
        context: Context,
        release: AppUpdateRelease,
        onProgress: (UpdateDownloadProgress) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val asset = release.apkAsset
            ?: return@withContext Result.failure(IllegalStateException("Im Release wurde keine APK-Datei gefunden."))
        val updatesDir = File(context.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        // Alte heruntergeladene APK-Dateien bereinigen.
        updatesDir.listFiles()?.forEach { file ->
            if (file.name != asset.name) {
                runCatching { file.delete() }
            }
        }
        val finalFile = File(updatesDir, asset.name)
        if (finalFile.isFile && asset.sizeBytes > 0L && finalFile.length() == asset.sizeBytes) {
            onProgress(UpdateDownloadProgress(bytesDownloaded = asset.sizeBytes, totalBytes = asset.sizeBytes))
            return@withContext Result.success(finalFile)
        }
        val tempFile = File(updatesDir, "${asset.name}.tmp")
        var conn: HttpURLConnection? = null
        try {
            if (tempFile.exists()) tempFile.delete()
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
            var downloaded = 0L
            var lastEmitMs = 0L
            val buffer = ByteArray(32 * 1024)
            conn.inputStream.use { input ->
                tempFile.outputStream().use { output ->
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
                    runCatching { output.fd.sync() }
                }
            }
            if (asset.sizeBytes > 0L && tempFile.length() != asset.sizeBytes) {
                tempFile.delete()
                return@withContext Result.failure(
                    IllegalStateException("Die heruntergeladene APK-Datei ist unvollständig."),
                )
            }
            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            onProgress(UpdateDownloadProgress(finalFile.length(), asset.sizeBytes.coerceAtLeast(finalFile.length())))
            Result.success(finalFile)
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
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

    fun installApk(context: Context, apkFile: File): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
