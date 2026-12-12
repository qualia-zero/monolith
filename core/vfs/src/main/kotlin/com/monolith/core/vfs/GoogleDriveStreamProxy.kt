package com.monolith.core.vfs

import android.content.Context
import com.monolith.core.common.MonolithDiagnostics
import com.monolith.core.model.VfsNode
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.BufferedReader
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
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Local loopback HTTP proxy for Google Drive media streams.
 *
 * Handles OAuth Bearer injection, HTTP Range requests, 401 token refresh,
 * and manual 302/307 redirect following without leaking Authorization headers
 * to googleusercontent.com CDN hosts.
 */
object GoogleDriveStreamProxy {
    private data class CachedStat(
        val node: VfsNode,
        val cachedAtMs: Long,
    )

    private val registrations = ConcurrentHashMap<String, String>()
    private val pathToToken = ConcurrentHashMap<String, String>()
    private val statCache = ConcurrentHashMap<String, CachedStat>()
    private val executor = Executors.newCachedThreadPool()

    private const val STAT_CACHE_TTL_MS = 60_000L
    private const val FILES_ENDPOINT = "https://www.googleapis.com/drive/v3/files"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 5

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
            try {
                sock.soTimeout = 30_000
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
                openUpstreamStream(ctx, fileId, start, end, totalSize, isRange).use { input ->
                    writeResponseHeaders(out, isRange, start, end, totalSize, contentLength, mime)
                    val buffer = ByteArray(64 * 1024)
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
            } catch (_: IOException) {
                // Client disconnected (e.g., player seek abort) - ignore cleanly.
            } catch (t: Throwable) {
                MonolithDiagnostics.logWarn("GoogleDriveStreamProxy", "Stream error: ${t.message}")
            }
        }
    }

    private fun openUpstreamStream(
        ctx: Context,
        fileId: String,
        start: Long,
        end: Long,
        totalSize: Long,
        isRange: Boolean,
    ): InputStream {
        val encodedId = URLEncoder.encode(fileId, Charsets.UTF_8.name())
        val baseUrl = "$FILES_ENDPOINT/$encodedId?alt=media"
        var attempt = 0

        while (true) {
            attempt++
            val accessToken = runBlocking { GoogleDriveAuthManager.getAccessToken(ctx) }
                ?: throw IOException("Google-Drive-Token fehlt.")

            var currentUrl = baseUrl
            var sendAuth = true
            var redirects = 0

            while (true) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    if (sendAuth) {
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

                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_UNAUTHORIZED && attempt == 1) {
                    conn.disconnect()
                    break
                }
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                        throw IOException("Google-Drive-Redirect fehlgeschlagen ($code).")
                    }
                    redirects++
                    currentUrl = URL(URL(currentUrl), location).toString()
                    sendAuth = currentUrl.startsWith("https://www.googleapis.com/", ignoreCase = true)
                    continue
                }
                if (code !in 200..299) {
                    val err = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
                    conn.disconnect()
                    throw IOException("Google-Drive-Stream-Fehler ($code): ${err.orEmpty()}")
                }

                val rawStream = BufferedInputStream(conn.inputStream, 64 * 1024)
                return object : java.io.FilterInputStream(rawStream) {
                    override fun close() {
                        try {
                            super.close()
                        } finally {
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
