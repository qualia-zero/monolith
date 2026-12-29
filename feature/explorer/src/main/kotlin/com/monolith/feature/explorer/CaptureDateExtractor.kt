package com.monolith.feature.explorer

import android.content.Context
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import com.monolith.core.common.MonolithCachePaths
import com.monolith.core.model.FileCategory
import com.monolith.core.model.LocationType
import com.monolith.core.model.VfsNode
import com.monolith.core.vfs.SmbVfsProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

internal object CaptureDateExtractor {
    private const val MAX_REMOTE_HEADER_BYTES = 256 * 1024
    private val EXIF_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
    private val VIDEO_COMPACT_UTC_MS: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSSX")
    private val VIDEO_COMPACT_UTC: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssX")
    private val VIDEO_COMPACT_PLAIN: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    private val cache = ConcurrentHashMap<String, Long>()
    @Volatile
    private var loadedFromDisk = false
    private val diskLock = Any()

    fun cacheKey(node: VfsNode): String = "${node.path}|${node.sizeBytes}|${node.lastModifiedMs}"

    fun getCached(node: VfsNode): Long? {
        if (node.dateTakenMs > 0L) return node.dateTakenMs
        return cache[cacheKey(node)]
    }

    private fun ensureLoaded(context: Context) {
        if (loadedFromDisk) return
        synchronized(diskLock) {
            if (loadedFromDisk) return
            val file = MonolithCachePaths.captureDateFile(context)
            if (file.isFile) {
                runCatching {
                    val obj = JSONObject(file.readText(Charsets.UTF_8))
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        cache[key] = obj.optLong(key, 0L)
                    }
                }
            }
            loadedFromDisk = true
        }
    }

    private fun persistCache(context: Context) {
        synchronized(diskLock) {
            runCatching {
                val obj = JSONObject()
                cache.forEach { (key, value) -> obj.put(key, value) }
                val target = MonolithCachePaths.captureDateFile(context)
                target.parentFile?.mkdirs()
                val temp = File(target.parentFile, "${target.name}.tmp")
                temp.writeText(obj.toString(), Charsets.UTF_8)
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
            }
        }
    }

    fun clearCache(context: Context) {
        synchronized(diskLock) {
            cache.clear()
            loadedFromDisk = true
            runCatching { MonolithCachePaths.captureDateFile(context).delete() }
            runCatching { File(context.applicationContext.filesDir, "capture_date_cache.json").delete() }
        }
    }

    suspend fun resolveForNodes(
        context: Context,
        nodes: List<VfsNode>,
    ): Map<String, Long> = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val smbProvider by lazy { SmbVfsProvider(context.applicationContext) }
        val result = HashMap<String, Long>()
        var dirty = false
        for (node in nodes) {
            if (node.isDirectory) continue
            if (node.category != FileCategory.IMAGE && node.category != FileCategory.VIDEO) continue
            if (node.dateTakenMs > 0L) {
                result[node.path] = node.dateTakenMs
                continue
            }
            val key = cacheKey(node)
            val cached = cache[key]
            if (cached != null) {
                result[node.path] = cached
                continue
            }
            val extracted = runCatching {
                when (node.locationType) {
                    LocationType.LOCAL,
                    LocationType.SDCARD,
                    LocationType.USB,
                    -> extractLocal(node)
                    LocationType.SMB -> extractSmb(node, smbProvider)
                    else -> 0L
                }
            }.getOrDefault(0L)
            cache[key] = extracted
            result[node.path] = extracted
            dirty = true
        }
        if (dirty) persistCache(context)
        result
    }

    private fun extractLocal(node: VfsNode): Long {
        val file = File(node.path)
        if (!file.isFile) return 0L
        return when (node.category) {
            FileCategory.IMAGE -> extractExifFromStream(file.inputStream())
            FileCategory.VIDEO -> extractVideoDate(file)
            else -> 0L
        }
    }

    private suspend fun extractSmb(node: VfsNode, smbProvider: SmbVfsProvider): Long {
        // Nur Bild-Header (max. 256 KB) laden, um Netzwerklast gering zu halten.
        if (node.category != FileCategory.IMAGE) return 0L
        val headerBytes = smbProvider.openInputStream(node.path).use { input ->
            readUpTo(input, MAX_REMOTE_HEADER_BYTES)
        }
        if (headerBytes.isEmpty()) return 0L
        return extractExifFromStream(ByteArrayInputStream(headerBytes))
    }

    private fun readUpTo(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes, 32 * 1024))
        val buffer = ByteArray(16 * 1024)
        var remaining = maxBytes
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    private fun extractExifFromStream(stream: InputStream): Long =
        stream.use { input ->
            val exif = ExifInterface(input)
            val original = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            val originalOffset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
            parseExifDateTime(original, originalOffset).takeIf { it > 0L }
                ?: parseExifDateTime(
                    exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED),
                    exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED),
                )
        }

    private fun extractVideoDate(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val raw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
            parseVideoMetadataDate(raw)
        } finally {
            runCatching { retriever.release() }
        }
    }

    internal fun parseExifDateTime(raw: String?, offset: String? = null): Long {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.startsWith("0000:")) return 0L
        val localDateTime = runCatching {
            LocalDateTime.parse(trimmed, EXIF_DATE_FORMATTER)
        }.getOrNull() ?: return 0L
        val zone = offset?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }
            ?: ZoneId.systemDefault()
        return localDateTime.atZone(zone).toInstant().toEpochMilli()
    }

    internal fun parseVideoMetadataDate(raw: String?): Long {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return 0L
        // Standard-ISO-8601 (z. B. 2024-08-15T12:34:56Z)
        runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()?.let { return it }
        runCatching { OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
        runCatching { LocalDateTime.parse(trimmed).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
            .getOrNull()?.let { return it }
        // Android-MediaMetadataRetriever-Format (z. B. 20240815T123456.000Z)
        runCatching { OffsetDateTime.parse(trimmed, VIDEO_COMPACT_UTC_MS).toInstant().toEpochMilli() }
            .getOrNull()?.let { return it }
        runCatching { OffsetDateTime.parse(trimmed, VIDEO_COMPACT_UTC).toInstant().toEpochMilli() }
            .getOrNull()?.let { return it }
        runCatching { LocalDateTime.parse(trimmed, VIDEO_COMPACT_PLAIN).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
            .getOrNull()?.let { return it }
        return 0L
    }
}
