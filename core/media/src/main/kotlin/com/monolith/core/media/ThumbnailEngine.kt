package com.monolith.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.monolith.core.common.MonolithCachePaths
import com.monolith.core.common.MonolithDiagnostics
import com.monolith.core.model.FileCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.roundToInt

/**
 * Thumbnail extraction and scaling engine for local audio/video media.
 */
object ThumbnailEngine {

    const val ART_MAX_LONG = 854
    const val ART_MAX_SHORT = 480
    const val ART_SIZE_SMALL = 192
    const val LIST_THUMB_DEFAULT_PX = 1024

    private const val LIST_CACHE_SCHEMA = "v5"
    private const val LIST_CACHE_MAX_BYTES = 64 * 1024 * 1024 // 64 MiB
    private const val FALLBACK_GENERATE_TIMEOUT_MS = 30_000L
    private const val DRIVE_FILES_URL_PREFIX = "https://www.googleapis.com/drive/v3/files/"

    private val listThumbnailCache = object : LruCache<String, Bitmap>(LIST_CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.allocationByteCount.coerceAtLeast(1)
    }

    private val knownThumbnailUrls = ConcurrentHashMap<String, String>()
    private val latestModifiedByPath = ConcurrentHashMap<String, Long>()
    private val pathLocks = ConcurrentHashMap<String, Mutex>()
    private val hexChars = "0123456789abcdef".toCharArray()
    @Volatile
    private var cachedThumbDir: File? = null
    private val fallbackExecutor = Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "monolith-thumb-extractor").apply { isDaemon = true }
    }

    private fun lockForPath(normalizedPath: String): Mutex =
        pathLocks.computeIfAbsent(normalizedPath) { Mutex() }

    /**
     * Normalizes a media URI or file path to the canonical VFS/local path used for thumbnail caching.
     */
    fun resolveMediaPath(uriOrPath: String): String {
        if (uriOrPath.startsWith("file://")) {
            return Uri.parse(uriOrPath).path ?: uriOrPath
        }
        if (uriOrPath.startsWith("http://127.0.0.1:")) {
            return smbPathResolver?.invoke(uriOrPath) ?: uriOrPath
        }
        if (uriOrPath.startsWith(DRIVE_FILES_URL_PREFIX)) {
            val tail = uriOrPath.removePrefix(DRIVE_FILES_URL_PREFIX)
            val encodedId = tail.substringBefore('?').substringBefore('/').trim()
            if (encodedId.isNotEmpty()) {
                val decodedId = runCatching {
                    URLDecoder.decode(encodedId, Charsets.UTF_8.name())
                }.getOrDefault(encodedId)
                return "gdrive://$decodedId"
            }
        }
        return uriOrPath
    }

    /**
     * Returns a cached list thumbnail immediately if present, or null.
     */
    fun getCachedListThumbnail(
        path: String,
        lastModifiedMs: Long = 0L,
        targetPx: Int = LIST_THUMB_DEFAULT_PX,
    ): Bitmap? {
        if (path.isBlank() || targetPx <= 0) return null
        val normalizedPath = resolveMediaPath(path)
        listThumbnailCache.get(listCacheKey(normalizedPath, lastModifiedMs, targetPx))?.let {
            return it
        }
        if (lastModifiedMs == 0L) {
            val knownModified = latestModifiedByPath[normalizedPath]
            if (knownModified != null) {
                return listThumbnailCache.get(listCacheKey(normalizedPath, knownModified, targetPx))
            }
        }
        return null
    }

    private val remoteExtractSemaphore = Semaphore(4)

    @Volatile
    var cloudTokenProvider: (() -> String?)? = null

    @Volatile
    var smbStreamUrlProvider: ((String) -> String?)? = null

    @Volatile
    var smbPathResolver: ((String) -> String?)? = null

    /**
     * Loads, downsamples (aspect-preserving), and caches a thumbnail on [Dispatchers.IO].
     */
    suspend fun loadListThumbnail(
        context: Context,
        path: String,
        category: FileCategory,
        lastModifiedMs: Long = 0L,
        targetPx: Int = LIST_THUMB_DEFAULT_PX,
        thumbnailUrl: String? = null,
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (path.isBlank() || targetPx <= 0) return@withContext null
        val normalizedPath = resolveMediaPath(path)
        if (!thumbnailUrl.isNullOrBlank()) {
            knownThumbnailUrls[normalizedPath] = thumbnailUrl
        }

        val cacheKey = listCacheKey(normalizedPath, lastModifiedMs, targetPx)
        getCachedListThumbnail(normalizedPath, lastModifiedMs, targetPx)?.let {
            return@withContext it
        }
        lockForPath(normalizedPath).withLock {
            getCachedListThumbnail(normalizedPath, lastModifiedMs, targetPx)?.let {
                return@withContext it
            }
            readDiskThumbnail(context, cacheKey)?.let { diskBmp ->
                listThumbnailCache.put(cacheKey, diskBmp)
                latestModifiedByPath[normalizedPath] = lastModifiedMs
                return@withContext diskBmp
            }

            val isDriveFile = normalizedPath.startsWith("gdrive://")
            val isSmbFile = normalizedPath.startsWith("smb://")
            val isDriveVideo = isDriveFile && category == FileCategory.VIDEO
            var effectiveThumbnailUrl = thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: knownThumbnailUrls[normalizedPath]

            if (!isDriveFile && !isSmbFile && isRemoteUri(normalizedPath) && effectiveThumbnailUrl.isNullOrBlank()) {
                MonolithDiagnostics.logWarn("ThumbnailEngine", "Cloud item has no thumbnailUrl: $normalizedPath (category=$category)")
                return@withContext null
            }
            if (!isDriveFile && !isSmbFile && !isRemoteUri(normalizedPath) &&
                category != FileCategory.IMAGE &&
                category != FileCategory.VIDEO &&
                category != FileCategory.AUDIO
            ) {
                return@withContext null
            }

            val decoded = try {
                when {
                    isSmbFile -> {
                        val streamUrl = smbStreamUrlProvider?.invoke(normalizedPath)
                        if (streamUrl.isNullOrBlank()) {
                            null
                        } else {
                            remoteExtractSemaphore.withPermit {
                                when (category) {
                                    FileCategory.IMAGE -> decodeRemoteImageSampled(streamUrl, targetPx)
                                    FileCategory.VIDEO -> runRetrieverWithTimeout(FALLBACK_GENERATE_TIMEOUT_MS) { retriever ->
                                        retriever.setDataSource(streamUrl, emptyMap())
                                        decodeEmbeddedPicture(retriever, targetPx) ?: extractNonBlackVideoFrame(retriever, targetPx)
                                    }
                                    FileCategory.AUDIO -> runRetrieverWithTimeout(FALLBACK_GENERATE_TIMEOUT_MS) { retriever ->
                                        retriever.setDataSource(streamUrl, emptyMap())
                                        decodeEmbeddedPicture(retriever, targetPx)
                                    }
                                    else -> null
                                }
                            }
                        }
                    }
                    isDriveVideo -> {
                        val extracted = remoteExtractSemaphore.withPermit {
                            decodeDriveVideoFallback(normalizedPath, targetPx)
                        }
                        if (extracted != null) {
                            extracted
                        } else {
                            if (effectiveThumbnailUrl == null) {
                                effectiveThumbnailUrl = fetchDriveThumbnailLink(normalizedPath)?.also {
                                    knownThumbnailUrls[normalizedPath] = it
                                }
                            }
                            effectiveThumbnailUrl?.let {
                                decodeRemoteThumbnail(upgradeDriveThumbnailUrl(it, targetPx))
                            }
                        }
                    }
                    isDriveFile -> {
                        val loaded = loadDriveThumbnailWithFallback(
                            normalizedPath = normalizedPath,
                            initialThumbnailUrl = effectiveThumbnailUrl,
                            category = category,
                            targetPx = targetPx,
                        )
                        if (loaded == null) {
                            MonolithDiagnostics.logWarn("ThumbnailEngine", "Cloud item thumbnail unavailable: $normalizedPath (category=$category)")
                        }
                        loaded
                    }
                    !effectiveThumbnailUrl.isNullOrBlank() -> decodeRemoteThumbnail(upgradeDriveThumbnailUrl(effectiveThumbnailUrl, targetPx))
                    else -> when (category) {
                        FileCategory.IMAGE -> decodeSampledImage(context, normalizedPath, targetPx)
                        FileCategory.VIDEO -> decodeVideoListThumbnail(context, normalizedPath, targetPx)
                        FileCategory.AUDIO -> decodeAudioCoverThumbnail(context, normalizedPath, targetPx)
                        else -> null
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                MonolithDiagnostics.logWarn("ThumbnailEngine", "List thumbnail load failed for $normalizedPath: ${t.message}")
                null
            } ?: return@withContext null

            val argb = ensureArgb8888(decoded)
            if (argb !== decoded) {
                decoded.recycle()
            }
            val prepared = scaleAspectPreserving(argb, targetPx, targetPx)
            if (prepared !== argb) {
                argb.recycle()
            }
            listThumbnailCache.put(cacheKey, prepared)
            latestModifiedByPath[normalizedPath] = lastModifiedMs
            writeDiskThumbnail(context, cacheKey, prepared)
            prepared
        }
    }

    private fun getThumbCacheDir(context: Context): File {
        cachedThumbDir?.let { if (it.isDirectory) return it }
        return synchronized(this) {
            cachedThumbDir?.let { if (it.isDirectory) return@synchronized it }
            MonolithCachePaths.thumbnailsDir(context).apply {
                mkdirs()
                cachedThumbDir = this
            }
        }
    }

    private fun toHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }

    private fun diskCacheFile(context: Context, cacheKey: String, ext: String = "jpg"): File {
        val dir = getThumbCacheDir(context)
        val digest = toHex(MessageDigest.getInstance("SHA-256").digest(cacheKey.toByteArray(Charsets.UTF_8)))
        return File(dir, "$digest.$ext")
    }

    private fun readDiskThumbnail(context: Context, cacheKey: String): Bitmap? {
        return runCatching {
            val jpgFile = diskCacheFile(context, cacheKey, "jpg")
            val isJpg = jpgFile.isFile
            val file = if (isJpg) jpgFile else diskCacheFile(context, cacheKey, "png")
            if (!file.isFile) return null
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = if (isJpg) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    private fun writeDiskThumbnail(context: Context, cacheKey: String, bitmap: Bitmap) {
        runCatching {
            val target = diskCacheFile(context, cacheKey, "jpg")
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
            }
        }
    }

    private fun upgradeDriveThumbnailUrl(url: String, targetPx: Int): String {
        if (!url.contains("googleusercontent.com") && !url.contains("googleapis.com")) return url
        return url.replace(Regex("""=s\d+(?=$|[-?&])"""), "=s$targetPx")
    }

    private fun fetchDriveThumbnailLink(gdrivePath: String): String? {
        val fileId = gdrivePath.removePrefix("gdrive://").trim()
        if (fileId.isEmpty()) return null
        val token = cloudTokenProvider?.invoke()?.takeIf { it.isNotBlank() } ?: return null
        val encodedId = URLEncoder.encode(fileId, Charsets.UTF_8.name())
        val url = "$DRIVE_FILES_URL_PREFIX$encodedId?fields=thumbnailLink"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("Authorization", "Bearer $token")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(body).optString("thumbnailLink", "").takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
            MonolithDiagnostics.logWarn("ThumbnailEngine", "Drive thumbnailLink lookup failed for $gdrivePath: ${t.message}")
            null
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun loadDriveThumbnailWithFallback(
        normalizedPath: String,
        initialThumbnailUrl: String?,
        category: FileCategory,
        targetPx: Int,
    ): Bitmap? {
        val triedUrls = LinkedHashSet<String>()
        suspend fun tryThumbnailUrl(rawUrl: String?): Bitmap? {
            if (rawUrl.isNullOrBlank()) return null
            val upgraded = upgradeDriveThumbnailUrl(rawUrl, targetPx)
            if (triedUrls.add(upgraded)) {
                decodeRemoteThumbnail(upgraded)?.let { return it }
            }
            if (rawUrl != upgraded && triedUrls.add(rawUrl)) {
                decodeRemoteThumbnail(rawUrl)?.let { return it }
            }
            return null
        }

        tryThumbnailUrl(initialThumbnailUrl)?.let { return it }

        val refreshedUrl = fetchDriveThumbnailLink(normalizedPath)
        if (!refreshedUrl.isNullOrBlank()) {
            knownThumbnailUrls[normalizedPath] = refreshedUrl
            tryThumbnailUrl(refreshedUrl)?.let { return it }
        }

        if (category == FileCategory.IMAGE) {
            return remoteExtractSemaphore.withPermit {
                decodeDriveImageFallback(normalizedPath, targetPx)
            }
        }
        return null
    }

    private fun decodeDriveImageFallback(
        gdrivePath: String,
        targetPx: Int,
    ): Bitmap? {
        val fileId = gdrivePath.removePrefix("gdrive://").trim()
        if (fileId.isEmpty()) return null
        val token = cloudTokenProvider?.invoke()?.takeIf { it.isNotBlank() } ?: return null
        val encodedId = URLEncoder.encode(fileId, Charsets.UTF_8.name())
        val downloadUrl = "$DRIVE_FILES_URL_PREFIX$encodedId?alt=media"
        return decodeRemoteImageSampled(downloadUrl, targetPx, bearerToken = token)
    }

    private fun decodeRemoteImageSampled(
        urlString: String,
        targetPx: Int,
        bearerToken: String? = null,
    ): Bitmap? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                MonolithDiagnostics.logWarn("ThumbnailEngine", "Remote image thumb failed (http=$code) for $urlString")
                return null
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, targetPx, targetPx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } finally {
            conn.disconnect()
        }
    }

    private fun decodeRemoteThumbnail(urlString: String): Bitmap? {
        fun fetch(token: String?): Pair<Int, Bitmap?> {
            val conn = (java.net.URL(urlString).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                instanceFollowRedirects = true
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            return try {
                val code = conn.responseCode
                if (code in 200..299) {
                    val bmp = conn.inputStream.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                    code to bmp
                } else {
                    code to null
                }
            } finally {
                conn.disconnect()
            }
        }

        val (code, first) = fetch(null)
        if (first != null) return first
        if (code == 200 || code == 302 || code == 401 || code == 403) {
            val token = cloudTokenProvider?.invoke()
            if (!token.isNullOrBlank()) {
                val (retryCode, retryBmp) = fetch(token)
                if (retryBmp == null) {
                    MonolithDiagnostics.logWarn("ThumbnailEngine", "Remote thumb retry failed ($retryCode) for $urlString")
                }
                return retryBmp
            }
        }
        MonolithDiagnostics.logWarn("ThumbnailEngine", "Remote thumb decode failed (http=$code) for $urlString")
        return null
    }

    private fun listCacheKey(path: String, lastModifiedMs: Long, targetPx: Int): String =
        "$path:$lastModifiedMs:$targetPx:$LIST_CACHE_SCHEMA"

    /**
     * Samples a 3x3 interior grid (25%, 50%, 75% width/height) to reject near-black frames.
     */
    fun isNonBlackBitmap(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return false

        val xs = intArrayOf(
            (w / 4).coerceIn(0, w - 1),
            (w / 2).coerceIn(0, w - 1),
            ((w * 3) / 4).coerceIn(0, w - 1),
        )
        val ys = intArrayOf(
            (h / 4).coerceIn(0, h - 1),
            (h / 2).coerceIn(0, h - 1),
            ((h * 3) / 4).coerceIn(0, h - 1),
        )

        for (y in ys) {
            for (x in xs) {
                val pixel = bitmap.getPixel(x, y)
                if ((pixel and 0x00F0F0F0) != 0) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Loads and scales artwork or a representative non-black video frame on [Dispatchers.IO],
     * reusing the shared thumbnail cache so each item is only fetched once.
     */
    suspend fun loadMediaThumbnail(
        context: Context,
        uriString: String,
        isVideo: Boolean,
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (uriString.isBlank()) return@withContext null
        val isRemote = isRemoteUri(uriString)
        val isDriveStream = isRemote && uriString.contains("googleapis.com/drive/")
        val isLocalProxyStream = uriString.startsWith("http://127.0.0.1:")
        if (isRemote && !isDriveStream && !isLocalProxyStream) return@withContext null

        val normalizedPath = resolveMediaPath(uriString)
        val isLocalFile = !isRemote && !normalizedPath.startsWith("gdrive://") && !normalizedPath.startsWith("smb://")
        val lastModifiedMs = when {
            isLocalFile && !normalizedPath.startsWith("content://") ->
                runCatching { File(normalizedPath).lastModified() }.getOrDefault(0L)
            else -> latestModifiedByPath[normalizedPath] ?: 0L
        }

        getCachedListThumbnail(normalizedPath, lastModifiedMs, LIST_THUMB_DEFAULT_PX)?.let {
            return@withContext it
        }
        lockForPath(normalizedPath).withLock {
            val effectiveModified = latestModifiedByPath[normalizedPath] ?: lastModifiedMs
            getCachedListThumbnail(normalizedPath, effectiveModified, LIST_THUMB_DEFAULT_PX)?.let {
                return@withContext it
            }
            val cacheKey = listCacheKey(normalizedPath, effectiveModified, LIST_THUMB_DEFAULT_PX)
            readDiskThumbnail(context, cacheKey)?.let { diskBmp ->
                listThumbnailCache.put(cacheKey, diskBmp)
                latestModifiedByPath[normalizedPath] = effectiveModified
                return@withContext diskBmp
            }
            if (effectiveModified != 0L) {
                val fallbackKey = listCacheKey(normalizedPath, 0L, LIST_THUMB_DEFAULT_PX)
                readDiskThumbnail(context, fallbackKey)?.let { diskBmp ->
                    listThumbnailCache.put(fallbackKey, diskBmp)
                    return@withContext diskBmp
                }
            }

            val raw = when {
                isLocalProxyStream -> {
                    runRetrieverWithTimeout(FALLBACK_GENERATE_TIMEOUT_MS) { retriever ->
                        retriever.setDataSource(uriString, emptyMap())
                        extractRetrieverMediaArt(retriever, isVideo)
                    }
                }
                isDriveStream -> {
                    val token = cloudTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
                        ?: return@withContext null
                    runRetrieverWithTimeout(FALLBACK_GENERATE_TIMEOUT_MS) { retriever ->
                        retriever.setDataSource(uriString, mapOf("Authorization" to "Bearer $token"))
                        extractRetrieverMediaArt(retriever, isVideo)
                    } ?: run {
                        val thumbUrl = knownThumbnailUrls[normalizedPath]
                            ?: fetchDriveThumbnailLink(normalizedPath)?.also { knownThumbnailUrls[normalizedPath] = it }
                        thumbUrl?.let {
                            decodeRemoteThumbnail(upgradeDriveThumbnailUrl(it, LIST_THUMB_DEFAULT_PX))
                        }
                    }
                }
                else -> {
                    val retriever = MediaMetadataRetriever()
                    try {
                        setDataSource(context, retriever, uriString)
                        extractRetrieverMediaArt(retriever, isVideo)
                    } catch (t: Throwable) {
                        MonolithDiagnostics.logWarn("ThumbnailEngine", "Thumbnail load failed for $uriString: ${t.message}")
                        null
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
            }

            val source = raw ?: return@withContext null
            val argb = ensureArgb8888(source)
            if (argb !== source) {
                source.recycle()
            }

            val scaled = scaleAspectPreserving(argb, LIST_THUMB_DEFAULT_PX, LIST_THUMB_DEFAULT_PX)
            if (scaled !== argb) {
                argb.recycle()
            }
            listThumbnailCache.put(cacheKey, scaled)
            latestModifiedByPath[normalizedPath] = effectiveModified
            writeDiskThumbnail(context, cacheKey, scaled)
            scaled
        }
    }

    private fun extractRetrieverMediaArt(
        retriever: MediaMetadataRetriever,
        isVideo: Boolean,
    ): Bitmap? {
        val embedded = retriever.embeddedPicture?.let { bytes ->
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }
        if (embedded != null) return embedded
        return if (isVideo) {
            extractNonBlackVideoFrame(retriever)
        } else {
            retriever.frameAtTime
        }
    }

    /**
     * Scales a bitmap to at most [ART_SIZE_SMALL] x [ART_SIZE_SMALL] preserving aspect ratio.
     */
    fun scaleToSmallIcon(bitmap: Bitmap): Bitmap {
        val argb = ensureArgb8888(bitmap)
        val scaled = scaleAspectPreserving(argb, ART_SIZE_SMALL, ART_SIZE_SMALL)
        if (argb !== bitmap && argb !== scaled) {
            argb.recycle()
        }
        return scaled
    }

    private fun setDataSource(
        context: Context,
        retriever: MediaMetadataRetriever,
        uriString: String,
    ) {
        when {
            uriString.startsWith("content://") -> {
                retriever.setDataSource(context, Uri.parse(uriString))
            }
            uriString.startsWith("file://") -> {
                val path = Uri.parse(uriString).path ?: uriString
                retriever.setDataSource(path)
            }
            else -> retriever.setDataSource(uriString)
        }
    }

    private fun isRemoteUri(uriString: String): Boolean {
        val lower = uriString.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("rtsp://") ||
            lower.startsWith("rtmp://")
    }

    private fun ensureArgb8888(bitmap: Bitmap): Bitmap {
        if (bitmap.config == Bitmap.Config.ARGB_8888) return bitmap
        return bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
    }

    private fun scaleAspectPreserving(src: Bitmap, maxW: Int, maxH: Int): Bitmap {
        val srcW = src.width
        val srcH = src.height
        if (srcW <= 0 || srcH <= 0) return src
        if (srcW <= maxW && srcH <= maxH) return src

        val scale = minOf(maxW.toFloat() / srcW.toFloat(), maxH.toFloat() / srcH.toFloat())
        val targetW = (srcW * scale).roundToInt().coerceAtLeast(1)
        val targetH = (srcH * scale).roundToInt().coerceAtLeast(1)
        val filter = srcW >= 128 && srcH >= 128
        return Bitmap.createScaledBitmap(src, targetW, targetH, filter)
    }

    private fun decodeSampledImage(context: Context, path: String, targetPx: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val isContentUri = path.startsWith("content://")
        if (isContentUri) {
            val uri = Uri.parse(path)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            } ?: return null
        } else {
            val localPath = resolveLocalFilePath(path)
            BitmapFactory.decodeFile(localPath, boundsOpts)
        }

        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, targetPx, targetPx)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        return if (isContentUri) {
            val uri = Uri.parse(path)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        } else {
            val localPath = resolveLocalFilePath(path)
            BitmapFactory.decodeFile(localPath, decodeOpts)
        }
    }

    private fun decodeVideoListThumbnail(context: Context, path: String, targetPx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        val extracted = try {
            setDataSource(context, retriever, path)
            decodeEmbeddedPicture(retriever, targetPx) ?: extractNonBlackVideoFrame(retriever, targetPx)
        } catch (t: Throwable) {
            MonolithDiagnostics.logWarn("ThumbnailEngine", "Local video thumbnail extraction failed for $path: ${t.message}")
            null
        } finally {
            runCatching { retriever.release() }
        }
        return extracted ?: decodeAndroidLocalVideoThumbnail(context, path, targetPx)
    }

    private fun decodeAndroidLocalVideoThumbnail(
        context: Context,
        path: String,
        targetPx: Int,
    ): Bitmap? {
        return try {
            if (path.startsWith("content://")) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.loadThumbnail(Uri.parse(path), Size(targetPx, targetPx), null)
                } else {
                    null
                }
            } else {
                val localPath = resolveLocalFilePath(path)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ThumbnailUtils.createVideoThumbnail(File(localPath), Size(targetPx, targetPx), null)
                } else {
                    @Suppress("DEPRECATION")
                    ThumbnailUtils.createVideoThumbnail(localPath, MediaStore.Video.Thumbnails.MINI_KIND)
                }
            }
        } catch (t: Throwable) {
            MonolithDiagnostics.logWarn("ThumbnailEngine", "Android local video thumbnail fallback failed for $path: ${t.message}")
            null
        }
    }

    /**
     * Fallback for Drive videos when Drive's thumbnailLink is missing or fails:
     * checks embedded cover art first, then extracts a frame at 30s within [FALLBACK_GENERATE_TIMEOUT_MS].
     */
    private fun decodeDriveVideoFallback(
        gdrivePath: String,
        targetPx: Int,
    ): Bitmap? {
        val fileId = gdrivePath.removePrefix("gdrive://").trim()
        if (fileId.isEmpty()) return null
        val token = cloudTokenProvider?.invoke()?.takeIf { it.isNotBlank() } ?: return null

        val encodedId = URLEncoder.encode(fileId, Charsets.UTF_8.name())
        val streamUrl = "$DRIVE_FILES_URL_PREFIX$encodedId?alt=media"
        return runRetrieverWithTimeout(FALLBACK_GENERATE_TIMEOUT_MS) { retriever ->
            retriever.setDataSource(streamUrl, mapOf("Authorization" to "Bearer $token"))
            decodeEmbeddedPicture(retriever, targetPx) ?: extractNonBlackVideoFrame(retriever, targetPx)
        }
    }

    private fun runRetrieverWithTimeout(
        timeoutMs: Long,
        block: (MediaMetadataRetriever) -> Bitmap?,
    ): Bitmap? {
        val retriever = MediaMetadataRetriever()
        val future = fallbackExecutor.submit(Callable {
            try {
                block(retriever)
            } finally {
                runCatching { retriever.release() }
            }
        })
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            future.cancel(true)
            runCatching { retriever.release() }
            MonolithDiagnostics.logWarn("ThumbnailEngine", "Fallback thumbnail generation timed out after ${timeoutMs}ms")
            null
        } catch (t: Throwable) {
            val cause = (t as? ExecutionException)?.cause ?: t
            MonolithDiagnostics.logWarn("ThumbnailEngine", "Fallback thumbnail generation failed: ${cause.message}")
            null
        }
    }

    private fun decodeEmbeddedPicture(retriever: MediaMetadataRetriever, targetPx: Int): Bitmap? {
        val bytes = retriever.embeddedPicture ?: return null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, targetPx, targetPx)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    private fun extractNonBlackVideoFrame(
        retriever: MediaMetadataRetriever,
        targetPx: Int? = null,
    ): Bitmap? {
        val candidateTimesUs = longArrayOf(30_000_000L)
        var fallbackFrame: Bitmap? = null
        val scaledBound = targetPx?.coerceAtLeast(256)

        for (timeUs in candidateTimesUs) {
            val frame = if (scaledBound != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    scaledBound,
                    scaledBound,
                )
            } else {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            if (frame != null) {
                if (isNonBlackBitmap(frame)) {
                    fallbackFrame?.recycle()
                    return frame
                }
                if (fallbackFrame == null) {
                    fallbackFrame = frame
                } else {
                    frame.recycle()
                }
            }
        }

        val defaultFrame = retriever.frameAtTime
        if (defaultFrame != null) {
            if (isNonBlackBitmap(defaultFrame) || fallbackFrame == null) {
                fallbackFrame?.recycle()
                return defaultFrame
            }
            defaultFrame.recycle()
        }
        return fallbackFrame
    }

    private fun decodeAudioCoverThumbnail(context: Context, path: String, targetPx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            setDataSource(context, retriever, path)
            val bytes = retriever.embeddedPicture ?: return null
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, targetPx, targetPx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun resolveLocalFilePath(path: String): String =
        if (path.startsWith("file://")) Uri.parse(path).path ?: path else path

    private fun calculateInSampleSize(
        rawWidth: Int,
        rawHeight: Int,
        reqWidth: Int,
        reqHeight: Int,
    ): Int {
        var inSampleSize = 1
        if (rawHeight > reqHeight || rawWidth > reqWidth) {
            val halfHeight = rawHeight / 2
            val halfWidth = rawWidth / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    /**
     * Returns the total size in bytes of all files in the thumbnail disk cache directory.
     */
    fun diskCacheSizeBytes(context: Context): Long {
        val dir = MonolithCachePaths.thumbnailsDir(context)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * Evicts all in-memory thumbnail caches and deletes the on-disk thumbnail cache directory.
     */
    fun clearAllCaches(context: Context) {
        listThumbnailCache.evictAll()
        knownThumbnailUrls.clear()
        latestModifiedByPath.clear()
        pathLocks.clear()
        cachedThumbDir = null
        MonolithCachePaths.thumbnailsDir(context).deleteRecursively()
        File(context.applicationContext.cacheDir, "thumb_cache").deleteRecursively()
    }
}
