package com.monolith.core.vfs

import android.content.Context
import com.monolith.core.common.MonolithDiagnostics
import com.monolith.core.model.VfsNode
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local loopback HTTP proxy for Google Drive media streams.
 *
 * Handles OAuth Bearer injection, HTTP Range requests, token and redirect URL caching,
 * 401 token refresh, parallel chunk prefetching, and manual 302/307 redirect following
 * without leaking Authorization headers to googleusercontent.com CDN hosts.
 */
object GoogleDriveStreamProxy {
    private data class CachedStat(
        val node: VfsNode,
        val cachedAtMs: Long,
    )

    private data class CachedToken(
        val token: String,
        val cachedAtMs: Long,
    )

    private data class CachedRedirect(
        val url: String,
        val cachedAtMs: Long,
    )

    private val registrations = ConcurrentHashMap<String, String>()
    private val pathToToken = ConcurrentHashMap<String, String>()
    private val statCache = ConcurrentHashMap<String, CachedStat>()
    private val tokenCache = ConcurrentHashMap<String, CachedToken>()
    private val redirectCache = ConcurrentHashMap<String, CachedRedirect>()
    private val executor = Executors.newCachedThreadPool()
    private val chunkExecutor = Executors.newFixedThreadPool(MAX_PARALLEL_CHUNKS * 2) { runnable ->
        Thread(runnable, "GoogleDriveStreamProxy-Chunk").apply { isDaemon = true }
    }

    private const val STAT_CACHE_TTL_MS = 10 * 60_000L
    private const val TOKEN_CACHE_TTL_MS = 5 * 60_000L
    private const val REDIRECT_CACHE_TTL_MS = 5 * 60_000L
    private const val FILES_ENDPOINT = "https://www.googleapis.com/drive/v3/files"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val MAX_REDIRECTS = 5
    private const val STREAM_BUFFER_SIZE = 64 * 1024
    internal const val CHUNK_SIZE_BYTES = 2L * 1024L * 1024L
    internal const val MAX_PARALLEL_CHUNKS = 4
    private const val SINGLE_REQUEST_THRESHOLD_BYTES = 512L * 1024L
    private const val MAX_CHUNK_RETRIES = 2
    private const val CHUNK_CACHE_DIR_NAME = "gdrive_stream_cache"
    private const val MIN_FREE_DISK_BYTES = 256L * 1024L * 1024L
    private const val STALE_FILE_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private val chunkCacheCleanupLock = Any()
    @Volatile
    private var lastCleanupFileId: String? = null

    /**
     * Optional provider returning the user's preload budget in bytes:
     * - `0L`: preload disabled (direct single stream without parallel prefetching)
     * - `Long.MAX_VALUE`: unlimited preload (full parallel prefetch window)
     * - positive value: cap parallel prefetch window to this budget
     */
    @Volatile
    var maxPrefetchBytesProvider: (() -> Long)? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var serverPort: Int = -1

    fun registerUrl(context: Context, drivePath: String, fileName: String): String {
        appContext = context.applicationContext
        val port = ensureStarted()
        val token = pathToToken.getOrPut(drivePath) {
            UUID.randomUUID().toString().replace("-", "").also { newToken ->
                registrations[newToken] = drivePath
            }
        }
        registrations[token] = drivePath
        val encodedName = URLEncoder.encode(fileName.ifBlank { "media" }, Charsets.UTF_8.name())
            .replace("+", "%20")
        return "http://127.0.0.1:$port/gdrive/$token/$encodedName"
    }

    @Synchronized
    private fun ensureStarted(): Int {
        if (serverSocket != null && serverPort > 0) return serverPort
        val socket = ServerSocket(0, 64, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        serverSocket = socket
        serverPort = socket.localPort
        Thread(
            {
                while (!socket.isClosed) {
                    try {
                        val client = socket.accept()
                        executor.submit { handleClient(client) }
                    } catch (_: IOException) {
                        break
                    }
                }
            },
            "GoogleDriveStreamProxy-Accept",
        ).apply { isDaemon = true }.start()
        return serverPort
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            var headersSent = false
            try {
                sock.soTimeout = 30_000
                sock.tcpNoDelay = true
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.US_ASCII))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val requestPath = parts[1]

                var rangeHeader: String? = null
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = line.substringAfter(':').trim()
                    }
                }

                val pathSegments = requestPath.substringBefore('?').trim('/').split('/')
                if (pathSegments.size < 2 || pathSegments[0] != "gdrive") {
                    writeStatus(sock.getOutputStream(), "404 Not Found")
                    return
                }
                val tokenKey = pathSegments[1]
                val drivePath = registrations[tokenKey] ?: run {
                    writeStatus(sock.getOutputStream(), "404 Not Found")
                    return
                }
                val ctx = appContext ?: run {
                    writeStatus(sock.getOutputStream(), "500 Internal Server Error")
                    return
                }

                val provider = GoogleDriveVfsProvider(ctx)
                val now = System.currentTimeMillis()
                val cached = statCache[tokenKey]?.takeIf { now - it.cachedAtMs < STAT_CACHE_TTL_MS }
                val node = cached?.node ?: runBlocking { provider.stat(drivePath) }?.also {
                    statCache[tokenKey] = CachedStat(it, now)
                } ?: run {
                    writeStatus(sock.getOutputStream(), "404 Not Found")
                    return
                }
                val totalSize = node.sizeBytes.coerceAtLeast(0L)
                val mime = node.mimeType.ifBlank { "application/octet-stream" }

                var start = 0L
                var end = if (totalSize > 0L) totalSize - 1L else -1L
                var isRange = false

                if (rangeHeader != null && rangeHeader.startsWith("bytes=", ignoreCase = true) && totalSize > 0L) {
                    val spec = rangeHeader.substringAfter("bytes=").substringBefore(',').trim()
                    val dashIdx = spec.indexOf('-')
                    if (dashIdx >= 0) {
                        val startStr = spec.substring(0, dashIdx).trim()
                        val endStr = spec.substring(dashIdx + 1).trim()
                        if (startStr.isEmpty() && endStr.isNotEmpty()) {
                            val suffix = endStr.toLongOrNull() ?: 0L
                            start = (totalSize - suffix).coerceAtLeast(0L)
                            end = totalSize - 1L
                            isRange = true
                        } else if (startStr.isNotEmpty()) {
                            start = startStr.toLongOrNull() ?: 0L
                            end = endStr.toLongOrNull()?.coerceAtMost(totalSize - 1L) ?: (totalSize - 1L)
                            isRange = true
                        }
                    }
                }

                if (isRange && (start >= totalSize || start > end)) {
                    val out = sock.getOutputStream()
                    out.write(
                        ("HTTP/1.1 416 Range Not Satisfiable\r\n" +
                            "Content-Range: bytes */$totalSize\r\n" +
                            "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII),
                    )
                    out.flush()
                    return
                }

                val contentLength = if (totalSize > 0L) (end - start + 1L) else -1L
                val out = sock.getOutputStream()

                if (method == "HEAD") {
                    writeResponseHeaders(out, isRange, start, end, totalSize, contentLength, mime)
                    return
                }

                val fileId = drivePath.removePrefix("gdrive://").trim('/')
                val maxPrefetchBytes = maxPrefetchBytesProvider?.invoke() ?: Long.MAX_VALUE
                val parallelism = computeParallelism(
                    totalSize = totalSize,
                    contentLength = contentLength,
                    maxPrefetchBytes = maxPrefetchBytes,
                )

                if (parallelism >= 2 && totalSize > 0L && contentLength > 0L) {
                    headersSent = streamParallelChunks(
                        ctx = ctx,
                        fileId = fileId,
                        out = out,
                        isRange = isRange,
                        start = start,
                        end = end,
                        totalSize = totalSize,
                        contentLength = contentLength,
                        mime = mime,
                        parallelism = parallelism,
                    )
                } else {
                    openUpstreamStream(ctx, fileId, start, end, totalSize, isRange).use { input ->
                        writeResponseHeaders(out, isRange, start, end, totalSize, contentLength, mime)
                        headersSent = true
                        val buffer = ByteArray(STREAM_BUFFER_SIZE)
                        var remaining = if (contentLength >= 0L) contentLength else Long.MAX_VALUE
                        while (remaining > 0L) {
                            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                            val read = input.read(buffer, 0, toRead)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            if (contentLength >= 0L) {
                                remaining -= read
                            }
                        }
                        out.flush()
                    }
                }
            } catch (_: IOException) {
                // Client disconnected (e.g., player seek abort) - ignore cleanly.
            } catch (t: Throwable) {
                MonolithDiagnostics.logWarn("GoogleDriveStreamProxy", "Stream error: ${t.message}")
                if (!headersSent) {
                    runCatching { writeStatus(sock.getOutputStream(), "502 Bad Gateway") }
                }
            }
        }
    }

    internal fun computeParallelism(
        totalSize: Long,
        contentLength: Long,
        maxPrefetchBytes: Long,
    ): Int {
        if (totalSize <= 0L || contentLength <= SINGLE_REQUEST_THRESHOLD_BYTES) return 1
        if (maxPrefetchBytes < CHUNK_SIZE_BYTES) return 1
        if (contentLength <= CHUNK_SIZE_BYTES) return 1
        val budgetChunks = (maxPrefetchBytes / CHUNK_SIZE_BYTES).coerceIn(1L, MAX_PARALLEL_CHUNKS.toLong()).toInt()
        val neededChunks = ((contentLength + CHUNK_SIZE_BYTES - 1L) / CHUNK_SIZE_BYTES)
            .coerceIn(1L, MAX_PARALLEL_CHUNKS.toLong())
            .toInt()
        return minOf(budgetChunks, neededChunks)
    }

    private fun streamParallelChunks(
        ctx: Context,
        fileId: String,
        out: OutputStream,
        isRange: Boolean,
        start: Long,
        end: Long,
        totalSize: Long,
        contentLength: Long,
        mime: String,
        parallelism: Int,
    ): Boolean {
        val cancelled = AtomicBoolean(false)
        val activeConnections = ConcurrentHashMap.newKeySet<HttpURLConnection>()
        val inFlight = ArrayDeque<Future<ByteArray>>(parallelism)
        var nextChunkStart = start
        var headersSent = false

        fun scheduleNext() {
            if (cancelled.get() || nextChunkStart > end) return
            val chunkStart = nextChunkStart
            val chunkEnd = minOf(chunkStart + CHUNK_SIZE_BYTES - 1L, end)
            nextChunkStart = chunkEnd + 1L
            val future = chunkExecutor.submit<ByteArray> {
                fetchChunkBytes(
                    ctx = ctx,
                    fileId = fileId,
                    chunkStart = chunkStart,
                    chunkEnd = chunkEnd,
                    totalSize = totalSize,
                    cancelled = cancelled,
                    activeConnections = activeConnections,
                )
            }
            inFlight.addLast(future)
        }

        try {
            repeat(parallelism) { scheduleNext() }
            while (inFlight.isNotEmpty() && !cancelled.get()) {
                val future = inFlight.removeFirst()
                val chunkBytes = try {
                    future.get()
                } catch (e: ExecutionException) {
                    val cause = e.cause
                    throw if (cause is IOException) cause else IOException(cause?.message ?: "Chunk-Download fehlgeschlagen.", cause)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Chunk-Download unterbrochen.", e)
                }

                if (!headersSent) {
                    writeResponseHeaders(out, isRange, start, end, totalSize, contentLength, mime)
                    headersSent = true
                }

                // Schedule the next chunk before writing so network download overlaps with socket output.
                scheduleNext()

                var offset = 0
                while (offset < chunkBytes.size && !cancelled.get()) {
                    val toWrite = minOf(STREAM_BUFFER_SIZE, chunkBytes.size - offset)
                    out.write(chunkBytes, offset, toWrite)
                    offset += toWrite
                }
            }
            out.flush()
            return headersSent
        } catch (t: Throwable) {
            cancelled.set(true)
            activeConnections.forEach { conn -> runCatching { conn.disconnect() } }
            activeConnections.clear()
            while (inFlight.isNotEmpty()) {
                inFlight.removeFirst().cancel(true)
            }
            if (!headersSent) {
                if (t is IOException) {
                    throw t
                }
                throw IOException(t.message ?: "Stream-Fehler", t)
            }
            throw t
        } finally {
            cancelled.set(true)
            activeConnections.forEach { conn -> runCatching { conn.disconnect() } }
            activeConnections.clear()
            while (inFlight.isNotEmpty()) {
                inFlight.removeFirst().cancel(true)
            }
        }
    }

    private fun chunkCacheDir(ctx: Context, fileId: String): File {
        val safeId = fileId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(File(ctx.applicationContext.cacheDir, CHUNK_CACHE_DIR_NAME), safeId)
    }

    private fun chunkCacheFile(ctx: Context, fileId: String, chunkStart: Long, chunkEnd: Long): File =
        File(chunkCacheDir(ctx, fileId), "${chunkStart}_${chunkEnd}.bin")

    private fun cleanupStaleFileCaches(ctx: Context, activeFileId: String) {
        if (lastCleanupFileId == activeFileId) return
        synchronized(chunkCacheCleanupLock) {
            if (lastCleanupFileId == activeFileId) return
            lastCleanupFileId = activeFileId
            val root = File(ctx.applicationContext.cacheDir, CHUNK_CACHE_DIR_NAME)
            val safeActive = activeFileId.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val now = System.currentTimeMillis()
            root.listFiles()?.forEach { dir ->
                if (dir.isDirectory && dir.name != safeActive && now - dir.lastModified() > STALE_FILE_CACHE_TTL_MS) {
                    runCatching { dir.deleteRecursively() }
                }
            }
        }
    }

    private fun readCachedChunk(ctx: Context, fileId: String, chunkStart: Long, chunkEnd: Long, expectedLength: Int): ByteArray? {
        return runCatching {
            val file = chunkCacheFile(ctx, fileId, chunkStart, chunkEnd)
            if (!file.isFile || file.length() != expectedLength.toLong()) return null
            file.readBytes()
        }.getOrNull()
    }

    private fun writeCachedChunk(ctx: Context, fileId: String, chunkStart: Long, chunkEnd: Long, data: ByteArray) {
        val budget = maxPrefetchBytesProvider?.invoke() ?: Long.MAX_VALUE
        if (budget <= 0L) return
        runCatching {
            val dir = chunkCacheDir(ctx, fileId)
            if (!dir.exists() && !dir.mkdirs()) return
            if (dir.usableSpace < MIN_FREE_DISK_BYTES + data.size.toLong()) return
            val target = File(dir, "${chunkStart}_${chunkEnd}.bin")
            val tmp = File(dir, "${target.name}.${Thread.currentThread().id}.tmp")
            tmp.writeBytes(data)
            if (!tmp.renameTo(target)) {
                tmp.delete()
            }
            dir.setLastModified(System.currentTimeMillis())
        }
    }

    private fun fetchChunkBytes(
        ctx: Context,
        fileId: String,
        chunkStart: Long,
        chunkEnd: Long,
        totalSize: Long,
        cancelled: AtomicBoolean,
        activeConnections: MutableSet<HttpURLConnection>,
    ): ByteArray {
        val expectedLength = (chunkEnd - chunkStart + 1L).toInt()
        cleanupStaleFileCaches(ctx, fileId)
        readCachedChunk(ctx, fileId, chunkStart, chunkEnd, expectedLength)?.let { return it }
        var lastError: IOException? = null
        val requiresPartial = chunkStart > 0L || chunkEnd < totalSize - 1L

        for (attempt in 0..MAX_CHUNK_RETRIES) {
            if (cancelled.get()) throw IOException("Abgebrochen.")
            try {
                openUpstreamStream(
                    ctx = ctx,
                    fileId = fileId,
                    start = chunkStart,
                    end = chunkEnd,
                    totalSize = totalSize,
                    isRange = true,
                    requirePartial = requiresPartial,
                    cancelled = cancelled,
                    activeConnections = activeConnections,
                    allowCachedRedirect = attempt == 0,
                ).use { input ->
                    val data = ByteArray(expectedLength)
                    var filled = 0
                    while (filled < expectedLength) {
                        if (cancelled.get()) throw IOException("Abgebrochen.")
                        val toRead = minOf(STREAM_BUFFER_SIZE, expectedLength - filled)
                        val read = input.read(data, filled, toRead)
                        if (read == -1) {
                            throw IOException("Unvollständiger Chunk ($filled/$expectedLength Bytes).")
                        }
                        filled += read
                    }
                    writeCachedChunk(ctx, fileId, chunkStart, chunkEnd, data)
                    return data
                }
            } catch (e: IOException) {
                if (cancelled.get()) throw e
                lastError = e
                redirectCache.remove(fileId)
            }
        }
        throw lastError ?: IOException("Chunk-Download fehlgeschlagen.")
    }

    private fun getCachedAccessToken(ctx: Context, forceRefresh: Boolean): String {
        val accountKey = GoogleDriveAuthManager.getActiveEmail(ctx).orEmpty().ifBlank { "default" }
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            tokenCache[accountKey]?.takeIf { now - it.cachedAtMs < TOKEN_CACHE_TTL_MS }?.let {
                return it.token
            }
        }
        val freshToken = runBlocking { GoogleDriveAuthManager.getAccessToken(ctx) }
            ?: throw IOException("Google-Drive-Token fehlt.")
        tokenCache[accountKey] = CachedToken(freshToken, now)
        return freshToken
    }

    private fun invalidateAccessToken(ctx: Context) {
        val accountKey = GoogleDriveAuthManager.getActiveEmail(ctx).orEmpty().ifBlank { "default" }
        tokenCache.remove(accountKey)
    }

    private fun openUpstreamStream(
        ctx: Context,
        fileId: String,
        start: Long,
        end: Long,
        totalSize: Long,
        isRange: Boolean,
        requirePartial: Boolean = false,
        cancelled: AtomicBoolean? = null,
        activeConnections: MutableSet<HttpURLConnection>? = null,
        allowCachedRedirect: Boolean = true,
    ): InputStream {
        val encodedId = URLEncoder.encode(fileId, Charsets.UTF_8.name())
        val baseUrl = "$FILES_ENDPOINT/$encodedId?alt=media"
        var attempt = 0

        while (true) {
            if (cancelled?.get() == true) throw IOException("Abgebrochen.")
            attempt++

            val now = System.currentTimeMillis()
            val cachedRedirectUrl = if (allowCachedRedirect && attempt == 1) {
                redirectCache[fileId]?.takeIf { now - it.cachedAtMs < REDIRECT_CACHE_TTL_MS }?.url
            } else {
                null
            }

            var currentUrl = cachedRedirectUrl ?: baseUrl
            var usingCachedRedirect = cachedRedirectUrl != null
            var sendAuth = currentUrl.startsWith("https://www.googleapis.com/", ignoreCase = true)
            var accessToken: String? = if (sendAuth) {
                getCachedAccessToken(ctx, forceRefresh = attempt > 1)
            } else {
                null
            }
            var redirects = 0

            while (true) {
                if (cancelled?.get() == true) throw IOException("Abgebrochen.")
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept-Encoding", "identity")
                    if (sendAuth && !accessToken.isNullOrBlank()) {
                        setRequestProperty("Authorization", "Bearer $accessToken")
                    }
                    if (isRange || start > 0L) {
                        val rangeValue = if (totalSize > 0L && end >= start) {
                            "bytes=$start-$end"
                        } else {
                            "bytes=$start-"
                        }
                        setRequestProperty("Range", rangeValue)
                    }
                }
                activeConnections?.add(conn)

                val code = try {
                    conn.responseCode
                } catch (e: IOException) {
                    activeConnections?.remove(conn)
                    conn.disconnect()
                    if (usingCachedRedirect) {
                        redirectCache.remove(fileId)
                        usingCachedRedirect = false
                        currentUrl = baseUrl
                        sendAuth = true
                        accessToken = getCachedAccessToken(ctx, forceRefresh = false)
                        redirects = 0
                        continue
                    }
                    throw e
                }

                if (usingCachedRedirect && code in listOf(401, 403, 404, 410)) {
                    activeConnections?.remove(conn)
                    conn.disconnect()
                    redirectCache.remove(fileId)
                    usingCachedRedirect = false
                    currentUrl = baseUrl
                    sendAuth = true
                    accessToken = getCachedAccessToken(ctx, forceRefresh = false)
                    redirects = 0
                    continue
                }

                if (code == HttpURLConnection.HTTP_UNAUTHORIZED && attempt == 1) {
                    activeConnections?.remove(conn)
                    conn.disconnect()
                    invalidateAccessToken(ctx)
                    redirectCache.remove(fileId)
                    break
                }

                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                    activeConnections?.remove(conn)
                    conn.disconnect()
                    if (location.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                        throw IOException("Google-Drive-Redirect fehlgeschlagen ($code).")
                    }
                    redirects++
                    currentUrl = URL(URL(currentUrl), location).toString()
                    sendAuth = currentUrl.startsWith("https://www.googleapis.com/", ignoreCase = true)
                    if (!sendAuth) {
                        redirectCache[fileId] = CachedRedirect(currentUrl, System.currentTimeMillis())
                    }
                    usingCachedRedirect = false
                    continue
                }

                if (code !in 200..299) {
                    val err = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
                    activeConnections?.remove(conn)
                    conn.disconnect()
                    throw IOException("Google-Drive-Stream-Fehler ($code): ${err.orEmpty()}")
                }

                if (requirePartial && code != HttpURLConnection.HTTP_PARTIAL) {
                    activeConnections?.remove(conn)
                    conn.disconnect()
                    throw IOException("Google Drive hat den Range-Header ignoriert (HTTP $code).")
                }

                val rawStream = BufferedInputStream(conn.inputStream, STREAM_BUFFER_SIZE)
                return object : FilterInputStream(rawStream) {
                    override fun close() {
                        try {
                            super.close()
                        } finally {
                            activeConnections?.remove(conn)
                            conn.disconnect()
                        }
                    }
                }
            }
        }
    }

    private fun writeResponseHeaders(
        out: OutputStream,
        isRange: Boolean,
        start: Long,
        end: Long,
        totalSize: Long,
        contentLength: Long,
        mime: String,
    ) {
        val headers = buildString {
            if (isRange) {
                append("HTTP/1.1 206 Partial Content\r\n")
                append("Content-Range: bytes $start-$end/$totalSize\r\n")
            } else {
                append("HTTP/1.1 200 OK\r\n")
            }
            append("Content-Type: $mime\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (contentLength >= 0L) {
                append("Content-Length: $contentLength\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun writeStatus(out: OutputStream, status: String) {
        runCatching {
            out.write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
        }
    }
}
