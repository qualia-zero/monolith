package com.monolith.core.common

import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Parser for standard M3U/M3U8 media playlists.
 *
 * HLS streaming manifests (containing `#EXT-X-*` tags) are intentionally not split into
 * individual entries so that libmpv can handle them natively as a single stream.
 */
object M3uPlaylistParser {

    private val tvgNameRegex = Regex("""tvg-name="([^"]+)"""")
    private val schemeRegex = Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*://""")

    private val hlsMarkers = listOf(
        "#EXT-X-TARGETDURATION",
        "#EXT-X-STREAM-INF",
        "#EXT-X-MEDIA-SEQUENCE",
        "#EXT-X-KEY",
        "#EXT-X-MAP",
        "#EXT-X-BYTERANGE",
        "#EXT-X-ENDLIST",
        "#EXT-X-PLAYLIST-TYPE",
        "#EXT-X-INDEPENDENT-SEGMENTS",
    )

    fun isHlsManifest(content: String): Boolean {
        val normalized = content.removePrefix("\uFEFF")
        return normalized.lineSequence().any { rawLine ->
            val line = rawLine.trim().uppercase()
            hlsMarkers.any { marker -> line.startsWith(marker) }
        }
    }

    /**
     * Parses [content] into a list of `(uri, title)` pairs.
     *
     * Returns an empty list if [content] is an HLS manifest or contains no valid entries.
     */
    fun parse(content: String, baseUri: String? = null): List<Pair<String, String>> {
        val cleaned = content.removePrefix("\uFEFF")
        if (cleaned.isBlank() || isHlsManifest(cleaned)) return emptyList()

        val entries = mutableListOf<Pair<String, String>>()
        var pendingTitle: String? = null

        for (rawLine in cleaned.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#")) {
                if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                    pendingTitle = extractExtInfTitle(line)
                }
                continue
            }

            val resolvedUri = resolveEntryUri(line, baseUri)
            if (resolvedUri.isNotBlank()) {
                val title = pendingTitle?.takeIf { it.isNotBlank() } ?: fallbackTitle(resolvedUri)
                entries.add(resolvedUri to title)
            }
            pendingTitle = null
        }

        return entries
    }

    private fun extractExtInfTitle(extInfLine: String): String {
        val afterComma = extInfLine.substringAfter(',', missingDelimiterValue = "").trim()
        if (afterComma.isNotEmpty()) return afterComma
        return tvgNameRegex.find(extInfLine)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun resolveEntryUri(entry: String, baseUri: String?): String {
        if (schemeRegex.containsMatchIn(entry)) {
            return entry
        }
        if (entry.startsWith("/")) {
            return File(entry).toURI().toString()
        }

        if (baseUri.isNullOrBlank()) {
            return entry
        }

        // Local file:// base URI
        if (baseUri.startsWith("file://", ignoreCase = true)) {
            val baseFile = runCatching { File(URI(baseUri)) }.getOrNull()
            if (baseFile != null) {
                val parent = baseFile.parentFile ?: return entry
                return runCatching { File(parent, entry).canonicalFile.toURI().toString() }
                    .getOrDefault(entry)
            }
        }

        // Plain local file path
        if (baseUri.startsWith("/")) {
            val parent = File(baseUri).parentFile ?: return entry
            return runCatching { File(parent, entry).canonicalFile.toURI().toString() }
                .getOrDefault(entry)
        }

        // Remote HTTP/HTTPS/SMB base URI
        return runCatching {
            URI(baseUri).resolve(entry).toString()
        }.getOrDefault(entry)
    }

    private fun fallbackTitle(uri: String): String {
        val withoutQuery = uri.substringBefore('?').substringBefore('#')
        val lastSegment = withoutQuery.substringAfterLast('/', withoutQuery)
        if (lastSegment.isBlank()) return uri
        return runCatching {
            URLDecoder.decode(lastSegment, StandardCharsets.UTF_8.name())
        }.getOrDefault(lastSegment)
    }
}
