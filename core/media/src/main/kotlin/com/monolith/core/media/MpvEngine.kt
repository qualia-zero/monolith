package com.monolith.core.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.Surface
import com.monolith.core.common.M3uPlaylistParser
import com.monolith.core.common.MimeNormalizer
import com.monolith.core.common.MonolithDiagnostics
import com.monolith.core.model.MediaTrack
import com.monolith.core.model.MediaTrackType
import com.monolith.core.model.PlaybackUiState
import `is`.xyz.mpv.MPVLib
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Unified libmpv playback engine singleton managing [PlaybackUiState].
 */
object MpvEngine : MPVLib.EventObserver, MPVLib.LogObserver {

    private const val TAG = "MpvEngine"
    private const val CACERT_ASSET = "cacert.pem"
    private const val HISTORY_SAVE_INTERVAL_MS = 5_000L
    private const val GOOGLE_DRIVE_API_PREFIX = "https://www.googleapis.com/drive/"
    private const val MAX_M3U_BYTES = 2 * 1024 * 1024
    private const val M3U_HTTP_TIMEOUT_MS = 5_000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initLock = Any()
    private val loadGeneration = AtomicLong(0L)

    @Volatile
    var bearerTokenProvider: ((String) -> String?)? = null

    @Volatile
    private var initialized = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var currentSurface: Surface? = null

    @Volatile
    private var pendingLoadTarget: String? = null

    @Volatile
    private var pendingLoadHeaders: String? = null

    @Volatile
    private var pendingLoadAutoPlay: Boolean = true

    @Volatile
    private var lastHttpHeaders: Map<String, String> = emptyMap()

    @Volatile
    private var isIdleActive: Boolean = true

    @Volatile
    private var isLoadingMedia: Boolean = false

    @Volatile
    private var playlistItems: List<Pair<String, String>> = emptyList()

    @Volatile
    private var currentIndex: Int = -1

    @Volatile
    private var lastFileLoaded: Boolean = false

    @Volatile
    private var lastMpvError: String? = null

    @Volatile
    private var lastHistorySaveWallMs: Long = 0L

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return
            val appCtx = context.applicationContext
            appContext = appCtx

            MonolithDiagnostics.init(appCtx)
            PlaybackHistoryStore.init(appCtx)
            PlayerSettingsStore.init(appCtx)

            val caFile = ensureCaCertFile(appCtx)
            val settings = PlayerSettingsStore.settings.value

            MPVLib.create(appCtx)

            if (caFile != null) {
                MPVLib.setOptionString("tls-ca-file", caFile.absolutePath)
                MPVLib.setOptionString("tls-verify", "yes")
            }

            MPVLib.setOptionString("profile", "fast")
            MPVLib.setOptionString("vo", "gpu")
            MPVLib.setOptionString("gpu-context", "android")
            MPVLib.setOptionString("opengl-es", "yes")
            MPVLib.setOptionString("ao", "audiotrack,opensles")
            MPVLib.setOptionString(
                "hwdec",
                if (settings.useHwDecoding) "mediacodec,mediacodec-copy" else "no",
            )
            MPVLib.setOptionString("hwdec-codecs", "all")
            MPVLib.setOptionString("vd-lavc-threads", "0")
            MPVLib.setOptionString("save-position-on-quit", "no")
            MPVLib.setOptionString("ytdl", "no")
            MPVLib.setOptionString("load-scripts", "no")
            MPVLib.setOptionString("keep-open", "yes")
            MPVLib.setOptionString("force-window", "yes")
            MPVLib.setOptionString("cache", "yes")
            MPVLib.setOptionString("cache-pause", "yes")
            MPVLib.setOptionString("cache-pause-wait", "2")
            applyPreloadOptions(settings.preloadEnabled, settings.preloadLimitMb, useSetOption = true)
            MPVLib.setOptionString("demuxer-seekable-cache", "yes")
            MPVLib.setOptionString("hr-seek-framedrop", "yes")
            MPVLib.setOptionString("framedrop", "vo")
            MPVLib.setOptionString("video-sync", "audio")
            MPVLib.setOptionString("network-timeout", "30")
            MPVLib.setOptionString(
                "demuxer-lavf-o",
                "reconnect=1,reconnect_streamed=1,reconnect_delay_max=5",
            )
            MPVLib.setOptionString("sub-font-size", settings.subtitleSize.toInt().toString())
            MPVLib.setOptionString("sub-visibility", if (settings.subtitlesEnabled) "yes" else "no")

            MPVLib.init()
            MPVLib.addObserver(this)
            MPVLib.addLogObserver(this)

            MPVLib.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            MPVLib.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            MPVLib.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            MPVLib.observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            MPVLib.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            MPVLib.observeProperty("demuxer-cache-duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            MPVLib.observeProperty("idle-active", MPVLib.MpvFormat.MPV_FORMAT_FLAG)

            initialized = true
            MonolithDiagnostics.logEvent("MPV_INIT")
        }
    }

    fun loadMedia(
        context: Context,
        uri: String,
        title: String = "",
        isVideo: Boolean = true,
        startPosMs: Long = 0L,
        playlist: List<Pair<String, String>> = emptyList(),
        httpHeaders: Map<String, String> = emptyMap(),
        autoPlay: Boolean = true,
        resolveM3u: Boolean = true,
    ) {
        val appCtx = context.applicationContext
        ensureInitialized(appCtx)
        persistCurrentPosition()
        val generation = loadGeneration.incrementAndGet()
        lastHttpHeaders = httpHeaders
        isIdleActive = false
        isLoadingMedia = true

        if (resolveM3u && (MimeNormalizer.isM3uPlaylistFileName(uri) || MimeNormalizer.isM3uPlaylistFileName(title))) {
            _uiState.update {
                it.copy(
                    mediaUri = uri,
                    title = title,
                    artist = "",
                    album = "",
                    isVideo = isVideo,
                    isPlaying = autoPlay,
                    isBuffering = true,
                    isEnded = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    cacheDurationSec = 0.0,
                    tracks = emptyList(),
                    hasPrevious = false,
                    hasNext = false,
                    errorMessage = null,
                )
            }
            scope.launch(Dispatchers.IO) {
                val parsedEntries = readAndParseM3uPlaylist(appCtx, uri, httpHeaders)
                withContext(Dispatchers.Main) {
                    if (generation != loadGeneration.get()) return@withContext
                    if (parsedEntries.isNotEmpty()) {
                        val (firstUri, firstTitle) = parsedEntries.first()
                        loadMedia(
                            context = appCtx,
                            uri = firstUri,
                            title = firstTitle,
                            isVideo = isVideo,
                            startPosMs = 0L,
                            playlist = parsedEntries,
                            httpHeaders = httpHeaders,
                            autoPlay = autoPlay,
                            resolveM3u = false,
                        )
                    } else {
                        loadMedia(
                            context = appCtx,
                            uri = uri,
                            title = title,
                            isVideo = isVideo,
                            startPosMs = startPosMs,
                            playlist = playlist,
                            httpHeaders = httpHeaders,
                            autoPlay = autoPlay,
                            resolveM3u = false,
                        )
                    }
                }
            }
            return
        }

        if (playlist.isNotEmpty()) {
            playlistItems = playlist
            currentIndex = playlist.indexOfFirst { it.first == uri }.coerceAtLeast(0)
        } else {
            playlistItems = listOf(uri to title)
            currentIndex = 0
        }

        val target = runCatching { resolveMediaTarget(appCtx, uri) }.getOrElse { err ->
            isLoadingMedia = false
            MonolithDiagnostics.logError(TAG, "Failed to resolve media target: $uri", err)
            _uiState.update {
                it.copy(
                    mediaUri = uri,
                    title = title,
                    isVideo = isVideo,
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = err.message ?: "Medium konnte nicht geöffnet werden.",
                )
            }
            return
        }

        val inBackground = _uiState.value.isBackground
        val settings = PlayerSettingsStore.settings.value
        applyPreloadOptions(settings.preloadEnabled, settings.preloadLimitMb, useSetOption = true)
        MPVLib.setPropertyString("vid", if (isVideo && !inBackground) "auto" else "no")

        if (startPosMs > 0L) {
            MPVLib.setOptionString("start", String.format(Locale.US, "%.3f", startPosMs / 1000.0))
        } else {
            MPVLib.setOptionString("start", "none")
        }

        _uiState.update {
            it.copy(
                mediaUri = uri,
                title = title,
                artist = "",
                album = "",
                isVideo = isVideo,
                isPlaying = autoPlay,
                isBuffering = true,
                isEnded = false,
                positionMs = startPosMs,
                durationMs = 0L,
                cacheDurationSec = 0.0,
                tracks = emptyList(),
                hasPrevious = hasPrevious(),
                hasNext = hasNext(),
                errorMessage = null,
            )
        }

        lastHistorySaveWallMs = System.currentTimeMillis()
        val isDriveUri = uri.startsWith(GOOGLE_DRIVE_API_PREFIX, ignoreCase = true)
        val hasAuthHeader = httpHeaders.keys.any { it.equals("Authorization", ignoreCase = true) }
        val tokenProvider = bearerTokenProvider

        if (isDriveUri && !hasAuthHeader && tokenProvider != null) {
            pendingLoadTarget = null
            pendingLoadHeaders = null
            scope.launch(Dispatchers.IO) {
                val token = runCatching { tokenProvider.invoke(uri) }
                    .onFailure { err ->
                        MonolithDiagnostics.logError(TAG, "Failed to resolve bearer token for: $uri", err)
                    }
                    .getOrNull()
                if (generation != loadGeneration.get()) return@launch
                val headerFields = buildHttpHeaderFields(httpHeaders, token)
                executeLoad(target, headerFields, isVideo, _uiState.value.isBackground, autoPlay)
            }
        } else {
            val headerFields = buildHttpHeaderFields(httpHeaders, bearerToken = null)
            executeLoad(target, headerFields, isVideo, inBackground, autoPlay)
        }

        scope.launch {
            val mkvInfo = MkvTagParser.parse(appCtx, uri)
            val mmrTags = if (mkvInfo == null || mkvInfo.title.isBlank()) {
                readRetrieverTags(appCtx, uri)
            } else {
                null
            }
            if (generation != loadGeneration.get() || _uiState.value.mediaUri != uri) return@launch
            val resolvedTitle = mkvInfo?.title.orEmpty().ifBlank { mmrTags?.first.orEmpty() }
            val resolvedArtist = mkvInfo?.artist.orEmpty().ifBlank { mmrTags?.second.orEmpty() }
            val resolvedAlbum = mkvInfo?.album.orEmpty().ifBlank { mmrTags?.third.orEmpty() }

            if (resolvedTitle.isNotBlank() || resolvedArtist.isNotBlank() || resolvedAlbum.isNotBlank()) {
                _uiState.update { state ->
                    if (state.mediaUri != uri) state
                    else state.copy(
                        title = resolvedTitle.ifBlank { state.title },
                        artist = state.artist.ifBlank { resolvedArtist },
                        album = state.album.ifBlank { resolvedAlbum },
                    )
                }
            }
            MediaPlaybackService.startOrUpdate(appCtx)
        }

        MediaPlaybackService.startOrUpdate(appCtx)
    }

    private fun isMpvIdle(): Boolean {
        return isIdleActive || (MPVLib.getPropertyBoolean("idle-active") == true)
    }

    private fun isAtEnd(): Boolean {
        val state = _uiState.value
        if (state.isEnded) return true
        if (MPVLib.getPropertyBoolean("eof-reached") == true) return true
        return state.durationMs > 0L && state.positionMs >= state.durationMs - 200L
    }

    private fun reloadCurrentMedia(startPosMs: Long, autoPlay: Boolean): Boolean {
        val ctx = appContext ?: return false
        val state = _uiState.value
        if (state.mediaUri.isBlank()) return false
        loadMedia(
            context = ctx,
            uri = state.mediaUri,
            title = state.title,
            isVideo = state.isVideo,
            startPosMs = startPosMs,
            playlist = playlistItems,
            httpHeaders = lastHttpHeaders,
            autoPlay = autoPlay,
        )
        return true
    }

    fun play() {
        if (!initialized) return
        if (pendingLoadTarget != null) {
            pendingLoadAutoPlay = true
            _uiState.update { it.copy(isPlaying = true, isEnded = false) }
            return
        }
        if (isMpvIdle() && !isLoadingMedia) {
            val startMs = if (isAtEnd()) 0L else _uiState.value.positionMs
            reloadCurrentMedia(startPosMs = startMs, autoPlay = true)
            return
        }
        if (isAtEnd()) {
            seekTo(0L)
        }
        MPVLib.setPropertyBoolean("pause", false)
        _uiState.update { it.copy(isPlaying = true, isEnded = false) }
    }

    fun pause() {
        if (!initialized) return
        if (pendingLoadTarget != null) {
            pendingLoadAutoPlay = false
            _uiState.update { it.copy(isPlaying = false) }
            return
        }
        MPVLib.setPropertyBoolean("pause", true)
        _uiState.update { it.copy(isPlaying = false) }
        persistCurrentPosition()
    }

    fun togglePlayPause() {
        if (!initialized) return
        if (pendingLoadTarget != null) {
            if (pendingLoadAutoPlay) pause() else play()
            return
        }
        val currentlyPaused = MPVLib.getPropertyBoolean("pause") ?: !_uiState.value.isPlaying
        if (currentlyPaused) {
            play()
        } else {
            pause()
        }
    }

    fun seekTo(ms: Long) {
        if (!initialized) return
        val targetMs = ms.coerceAtLeast(0L)
        val wasPlaying = _uiState.value.isPlaying
        _uiState.update {
            it.copy(
                positionMs = targetMs,
                cacheDurationSec = 0.0,
                isEnded = false,
            )
        }
        if (pendingLoadTarget == null && isMpvIdle()) {
            reloadCurrentMedia(startPosMs = targetMs, autoPlay = wasPlaying)
            return
        }
        val sec = targetMs / 1000.0
        MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.3f", sec), "absolute"))
    }

    fun seekBy(deltaMs: Long) {
        if (!initialized) return
        val state = _uiState.value
        val maxDuration = if (state.durationMs > 0L) state.durationMs else Long.MAX_VALUE
        val targetMs = (state.positionMs + deltaMs).coerceIn(0L, maxDuration)
        _uiState.update {
            it.copy(
                cacheDurationSec = 0.0,
                isEnded = false,
            )
        }
        if (pendingLoadTarget == null && isMpvIdle()) {
            reloadCurrentMedia(startPosMs = targetMs, autoPlay = state.isPlaying)
            return
        }
        val sec = deltaMs / 1000.0
        MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.3f", sec), "relative+exact"))
    }

    fun setSpeed(speed: Float) {
        if (!initialized) return
        val clamped = speed.coerceIn(0.25f, 4.0f)
        MPVLib.setPropertyDouble("speed", clamped.toDouble())
        _uiState.update { it.copy(speed = clamped) }
    }

    fun setSubtitleSize(size: Float) {
        PlayerSettingsStore.update { it.copy(subtitleSize = size) }
        if (!initialized) return
        MPVLib.setPropertyDouble("sub-font-size", size.toDouble())
    }

    fun setSubtitlesEnabled(enabled: Boolean) {
        PlayerSettingsStore.update { it.copy(subtitlesEnabled = enabled) }
        if (!initialized) return
        MPVLib.setPropertyString("sub-visibility", if (enabled) "yes" else "no")
    }

    fun setHwDecoding(enabled: Boolean) {
        PlayerSettingsStore.update { it.copy(useHwDecoding = enabled) }
        if (!initialized) return
        MPVLib.setPropertyString("hwdec", if (enabled) "mediacodec,mediacodec-copy" else "no")
    }

    fun reloadCurrentMediaAtPosition() {
        if (!initialized) return
        val state = _uiState.value
        if (state.mediaUri.isBlank() || isMpvIdle()) return
        reloadCurrentMedia(
            startPosMs = state.positionMs,
            autoPlay = state.isPlaying,
        )
    }

    fun setPreload(enabled: Boolean, limitMb: Int) {
        val sanitized = limitMb.coerceAtLeast(0)
        PlayerSettingsStore.update { it.copy(preloadEnabled = enabled, preloadLimitMb = sanitized) }
        if (!initialized) return
        applyPreloadOptions(enabled, sanitized, useSetOption = false)
    }

    private fun applyPreloadOptions(enabled: Boolean, limitMb: Int, useSetOption: Boolean) {
        val maxBytes: String
        val maxBackBytes: String
        val readaheadSecs: String
        val streamBufferSize: String
        if (!enabled) {
            maxBytes = "4MiB"
            maxBackBytes = "1MiB"
            readaheadSecs = "2"
            streamBufferSize = "512KiB"
        } else if (limitMb == 0) {
            maxBytes = "64GiB"
            maxBackBytes = "512MiB"
            readaheadSecs = "864000"
            streamBufferSize = "4MiB"
        } else {
            val backMb = (limitMb / 4).coerceIn(1, 512)
            maxBytes = "${limitMb}MiB"
            maxBackBytes = "${backMb}MiB"
            readaheadSecs = "864000"
            streamBufferSize = "4MiB"
        }
        if (useSetOption) {
            MPVLib.setOptionString("demuxer-max-bytes", maxBytes)
            MPVLib.setOptionString("demuxer-max-back-bytes", maxBackBytes)
            MPVLib.setOptionString("demuxer-readahead-secs", readaheadSecs)
            MPVLib.setOptionString("cache-secs", readaheadSecs)
            MPVLib.setOptionString("stream-buffer-size", streamBufferSize)
        } else {
            MPVLib.setPropertyString("demuxer-max-bytes", maxBytes)
            MPVLib.setPropertyString("demuxer-max-back-bytes", maxBackBytes)
            MPVLib.setPropertyString("demuxer-readahead-secs", readaheadSecs)
            MPVLib.setPropertyString("cache-secs", readaheadSecs)
            MPVLib.setPropertyString("stream-buffer-size", streamBufferSize)
        }
    }

    fun selectAudioTrack(id: Int) {
        if (!initialized) return
        MPVLib.setPropertyInt("aid", id)
        refreshTracks()
    }

    fun selectSubtitleTrack(id: Int) {
        if (!initialized) return
        if (id <= 0) {
            MPVLib.setPropertyString("sid", "no")
        } else {
            MPVLib.setPropertyInt("sid", id)
        }
        refreshTracks()
    }

    fun hasNext(): Boolean = currentIndex in 0 until (playlistItems.size - 1)

    fun hasPrevious(): Boolean = currentIndex > 0

    fun skipNext() {
        val ctx = appContext ?: return
        if (!hasNext()) return
        currentIndex += 1
        val (nextUri, nextTitle) = playlistItems[currentIndex]
        loadMedia(
            context = ctx,
            uri = nextUri,
            title = nextTitle,
            isVideo = _uiState.value.isVideo,
            startPosMs = 0L,
            playlist = playlistItems,
            httpHeaders = lastHttpHeaders,
            resolveM3u = false,
        )
    }

    fun skipPrevious(restartFirst: Boolean = true) {
        val ctx = appContext ?: return
        if ((restartFirst && _uiState.value.positionMs > 5_000L) || !hasPrevious()) {
            seekTo(0L)
            return
        }
        currentIndex -= 1
        val (prevUri, prevTitle) = playlistItems[currentIndex]
        loadMedia(
            context = ctx,
            uri = prevUri,
            title = prevTitle,
            isVideo = _uiState.value.isVideo,
            startPosMs = 0L,
            playlist = playlistItems,
            httpHeaders = lastHttpHeaders,
            resolveM3u = false,
        )
    }

    fun onSurfaceCreated(surface: Surface) {
        currentSurface = surface
        if (!initialized) return
        if (!_uiState.value.isBackground) {
            MPVLib.attachSurface(surface)
            MPVLib.setPropertyString("force-window", "yes")
            if (_uiState.value.isVideo) {
                MPVLib.setPropertyString("vid", "auto")
            }
            val pending = pendingLoadTarget
            if (pending != null) {
                val pendingHeaders = pendingLoadHeaders
                val autoPlay = pendingLoadAutoPlay
                pendingLoadTarget = null
                pendingLoadHeaders = null
                pendingLoadAutoPlay = true
                isIdleActive = false
                MPVLib.setOptionString("http-header-fields", pendingHeaders ?: "")
                MPVLib.command(arrayOf("loadfile", pending, "replace"))
                MPVLib.setPropertyBoolean("pause", !autoPlay)
            }
        }
    }

    fun onSurfaceChanged(w: Int, h: Int) {
        if (!initialized || w <= 0 || h <= 0) return
        MPVLib.setPropertyString("android-surface-size", "${w}x${h}")
    }

    private fun pauseIfVideoOnlyBeforeDetachingVideo() {
        val state = _uiState.value
        if (!state.isVideo || !state.isPlaying) return
        val hasAudioTrack = if (state.tracks.isNotEmpty()) {
            state.tracks.any { it.type == MediaTrackType.AUDIO }
        } else {
            val aid = MPVLib.getPropertyString("aid")
            aid != null && aid != "no"
        }
        if (!hasAudioTrack) {
            MPVLib.setPropertyBoolean("pause", true)
        }
    }

    fun onSurfaceDestroyed() {
        currentSurface = null
        if (!initialized) return
        if (_uiState.value.isVideo) {
            pauseIfVideoOnlyBeforeDetachingVideo()
            MPVLib.setPropertyString("vid", "no")
        }
        MPVLib.setPropertyString("force-window", "no")
        MPVLib.detachSurface()
    }

    fun onBackgroundChanged(inBackground: Boolean) {
        _uiState.update { it.copy(isBackground = inBackground) }
        if (!initialized) return
        if (inBackground) {
            pauseIfVideoOnlyBeforeDetachingVideo()
            MPVLib.setPropertyString("vid", "no")
            MPVLib.setPropertyString("force-window", "no")
            MPVLib.detachSurface()
        } else {
            val surface = currentSurface
            if (surface != null) {
                MPVLib.attachSurface(surface)
                MPVLib.setPropertyString("force-window", "yes")
                if (_uiState.value.isVideo) {
                    MPVLib.setPropertyString("vid", "auto")
                }
            }
        }
    }

    fun stopAndReset() {
        loadGeneration.incrementAndGet()
        pendingLoadTarget = null
        pendingLoadHeaders = null
        pendingLoadAutoPlay = true
        lastHttpHeaders = emptyMap()
        persistCurrentPosition()
        if (initialized) {
            MPVLib.setOptionString("http-header-fields", "")
            MPVLib.command(arrayOf("stop"))
        }
        isIdleActive = true
        isLoadingMedia = false
        playlistItems = emptyList()
        currentIndex = -1
        _uiState.value = PlaybackUiState()
        appContext?.let { MediaPlaybackService.stopService(it) }
    }

    private fun readAndParseM3uPlaylist(
        context: Context,
        uriString: String,
        httpHeaders: Map<String, String>,
    ): List<Pair<String, String>> {
        val content = runCatching {
            when {
                uriString.startsWith("file://", ignoreCase = true) -> {
                    val path = Uri.parse(uriString).path ?: return emptyList()
                    val file = File(path)
                    if (!file.isFile || file.length() > MAX_M3U_BYTES) return emptyList()
                    file.readText(StandardCharsets.UTF_8)
                }
                uriString.startsWith("content://", ignoreCase = true) -> {
                    context.contentResolver.openInputStream(Uri.parse(uriString))?.use { stream ->
                        readStreamCapped(stream, MAX_M3U_BYTES)
                    } ?: return emptyList()
                }
                uriString.startsWith("http://", ignoreCase = true) ||
                    uriString.startsWith("https://", ignoreCase = true) -> {
                    val conn = (URL(uriString).openConnection() as HttpURLConnection).apply {
                        connectTimeout = M3U_HTTP_TIMEOUT_MS
                        readTimeout = M3U_HTTP_TIMEOUT_MS
                        instanceFollowRedirects = true
                        httpHeaders.forEach { (key, value) -> setRequestProperty(key, value) }
                    }
                    try {
                        if (conn.responseCode !in 200..299) return emptyList()
                        conn.inputStream.use { stream ->
                            readStreamCapped(stream, MAX_M3U_BYTES)
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
                else -> return emptyList()
            }
        }.onFailure { err ->
            MonolithDiagnostics.logWarn(TAG, "M3U playlist read failed for $uriString: ${err.message}")
        }.getOrNull() ?: return emptyList()

        return M3uPlaylistParser.parse(content, baseUri = uriString)
    }

    private fun readStreamCapped(stream: java.io.InputStream, maxBytes: Int): String? {
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(chunk)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            buffer.write(chunk, 0, read)
        }
        return buffer.toString(StandardCharsets.UTF_8.name())
    }

    private fun buildHttpHeaderFields(
        httpHeaders: Map<String, String>,
        bearerToken: String?,
    ): String {
        val merged = LinkedHashMap<String, String>(httpHeaders.size + 1)
        merged.putAll(httpHeaders)
        if (!bearerToken.isNullOrBlank()) {
            merged["Authorization"] = "Bearer $bearerToken"
        }
        if (merged.isEmpty()) return ""
        return merged.entries.joinToString(",") { (key, value) -> "$key: $value" }
    }

    private fun executeLoad(
        target: String,
        headerFields: String,
        isVideo: Boolean,
        inBackground: Boolean,
        autoPlay: Boolean = true,
    ) {
        MPVLib.setOptionString("http-header-fields", headerFields)
        if (isVideo && currentSurface == null && !inBackground) {
            pendingLoadTarget = target
            pendingLoadHeaders = headerFields
            pendingLoadAutoPlay = autoPlay
        } else {
            pendingLoadTarget = null
            pendingLoadHeaders = null
            pendingLoadAutoPlay = true
            isIdleActive = false
            MPVLib.command(arrayOf("loadfile", target, "replace"))
            MPVLib.setPropertyBoolean("pause", !autoPlay)
        }
    }

    fun resolveMediaTarget(context: Context, uriString: String): String {
        return when {
            uriString.startsWith("file://") -> {
                Uri.parse(uriString).path ?: uriString
            }
            uriString.startsWith("content://") -> {
                val pfd = context.contentResolver.openFileDescriptor(Uri.parse(uriString), "r")
                    ?: throw IllegalStateException("Cannot open content URI: $uriString")
                val fd = pfd.detachFd()
                "fd://$fd"
            }
            else -> uriString
        }
    }

    override fun eventProperty(property: String) {
        // No-op
    }

    override fun eventProperty(property: String, value: Long) {
        // No-op
    }

    override fun eventProperty(property: String, value: Boolean) {
        when (property) {
            "pause" -> _uiState.update { it.copy(isPlaying = !value) }
            "eof-reached" -> {
                _uiState.update {
                    it.copy(
                        isEnded = value,
                        isPlaying = if (value) false else it.isPlaying,
                    )
                }
                if (value) {
                    val state = _uiState.value
                    if (state.mediaUri.isNotBlank()) {
                        PlaybackHistoryStore.clearPosition(state.mediaUri)
                    }
                }
            }
            "paused-for-cache" -> _uiState.update { it.copy(isBuffering = value) }
            "idle-active" -> {
                isIdleActive = value
                if (value && !isLoadingMedia && _uiState.value.mediaUri.isNotBlank() && pendingLoadTarget == null) {
                    _uiState.update { it.copy(isPlaying = false, isBuffering = false, isEnded = true) }
                }
            }
        }
    }

    override fun eventProperty(property: String, value: String) {
        // No-op
    }

    override fun eventProperty(property: String, value: Double) {
        when (property) {
            "duration" -> {
                val ms = (value * 1000.0).toLong().coerceAtLeast(0L)
                _uiState.update { it.copy(durationMs = ms) }
            }
            "time-pos" -> {
                val ms = (value * 1000.0).toLong().coerceAtLeast(0L)
                _uiState.update { it.copy(positionMs = ms) }
                val now = System.currentTimeMillis()
                if (now - lastHistorySaveWallMs >= HISTORY_SAVE_INTERVAL_MS) {
                    lastHistorySaveWallMs = now
                    persistCurrentPosition()
                }
            }
            "demuxer-cache-duration" -> {
                _uiState.update { it.copy(cacheDurationSec = value.coerceAtLeast(0.0)) }
            }
        }
    }

    override fun event(eventId: Int) {
        when (eventId) {
            MPVLib.MpvEvent.MPV_EVENT_START_FILE -> {
                isIdleActive = false
                isLoadingMedia = false
                lastFileLoaded = false
                lastMpvError = null
            }
            MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                isIdleActive = false
                isLoadingMedia = false
                lastFileLoaded = true
                lastMpvError = null
                if (_uiState.value.mediaUri.isBlank()) return
                refreshTracks()
                readMpvMetadataFallback()
                val paused = MPVLib.getPropertyBoolean("pause")
                _uiState.update {
                    it.copy(
                        isBuffering = false,
                        isEnded = false,
                        isPlaying = if (paused != null) !paused else it.isPlaying,
                    )
                }
                if (_uiState.value.mediaUri.isNotBlank()) {
                    appContext?.let { MediaPlaybackService.startOrUpdate(it) }
                }
            }
            MPVLib.MpvEvent.MPV_EVENT_SEEK -> {
                _uiState.update { it.copy(cacheDurationSec = 0.0, isEnded = false) }
            }
            MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                val cached = (MPVLib.getPropertyDouble("demuxer-cache-duration") ?: 0.0).coerceAtLeast(0.0)
                val paused = MPVLib.getPropertyBoolean("pause")
                _uiState.update {
                    it.copy(
                        isBuffering = false,
                        isEnded = false,
                        cacheDurationSec = cached,
                        isPlaying = if (paused != null) !paused else it.isPlaying,
                    )
                }
            }
            MPVLib.MpvEvent.MPV_EVENT_END_FILE -> {
                persistCurrentPosition()
                val failedToLoad = !lastFileLoaded && _uiState.value.mediaUri.isNotBlank() && pendingLoadTarget == null
                val errorMsg = if (failedToLoad) {
                    val detail = lastMpvError
                    when {
                        detail != null && detail.contains("HTTP error", ignoreCase = true) -> {
                            val code = Regex("""HTTP error\s+(\d{3})""", RegexOption.IGNORE_CASE)
                                .find(detail)?.groupValues?.getOrNull(1)
                            if (code != null) {
                                "Stream oder Datei konnte nicht geöffnet werden (HTTP $code)."
                            } else {
                                "Stream oder Datei konnte nicht geöffnet werden."
                            }
                        }
                        else -> "Stream oder Datei konnte nicht geöffnet werden."
                    }
                } else {
                    null
                }
                _uiState.update {
                    it.copy(
                        isBuffering = false,
                        isPlaying = if (failedToLoad) false else it.isPlaying,
                        isEnded = if (failedToLoad) true else it.isEnded,
                        errorMessage = errorMsg ?: it.errorMessage,
                    )
                }
            }
        }
    }

    override fun logMessage(prefix: String, level: Int, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (level <= 20) {
            MonolithDiagnostics.logError("mpv:$prefix", trimmed)
            if (!lastFileLoaded && lastMpvError == null) {
                lastMpvError = trimmed
            }
        } else if (level <= 30) {
            MonolithDiagnostics.logWarn("mpv:$prefix", trimmed)
        }
    }

    private fun refreshTracks() {
        val count = MPVLib.getPropertyInt("track-list/count") ?: 0
        val tracks = ArrayList<MediaTrack>(count)
        for (i in 0 until count) {
            val typeStr = MPVLib.getPropertyString("track-list/$i/type") ?: continue
            val type = when (typeStr) {
                "video" -> MediaTrackType.VIDEO
                "audio" -> MediaTrackType.AUDIO
                "sub" -> MediaTrackType.SUBTITLE
                else -> continue
            }
            val id = MPVLib.getPropertyInt("track-list/$i/id") ?: continue
            val title = MPVLib.getPropertyString("track-list/$i/title").orEmpty()
            val lang = MPVLib.getPropertyString("track-list/$i/lang").orEmpty()
            val selected = MPVLib.getPropertyBoolean("track-list/$i/selected") ?: false
            tracks.add(
                MediaTrack(
                    type = type,
                    id = id,
                    title = title,
                    language = lang,
                    isSelected = selected,
                ),
            )
        }
        _uiState.update { it.copy(tracks = tracks) }
    }

    private fun readMpvMetadataFallback() {
        val tagTitle = MPVLib.getPropertyString("metadata/by-key/title")?.trim().orEmpty()
            .ifBlank { MPVLib.getPropertyString("metadata/by-key/TITLE")?.trim().orEmpty() }
        val mpvTitle = MPVLib.getPropertyString("media-title")?.trim().orEmpty()
        val mpvArtist = (MPVLib.getPropertyString("metadata/by-key/artist")
            ?: MPVLib.getPropertyString("metadata/by-key/ARTIST")
            ?: MPVLib.getPropertyString("metadata/by-key/album_artist")
            ?: "").trim()
        val mpvAlbum = (MPVLib.getPropertyString("metadata/by-key/album")
            ?: MPVLib.getPropertyString("metadata/by-key/ALBUM")
            ?: "").trim()

        _uiState.update { state ->
            val resolvedTitle = when {
                tagTitle.isNotBlank() -> tagTitle
                state.title.isNotBlank() -> state.title
                else -> mpvTitle
            }
            state.copy(
                title = resolvedTitle,
                artist = state.artist.ifBlank { mpvArtist },
                album = state.album.ifBlank { mpvAlbum },
            )
        }
    }

    private fun readRetrieverTags(context: Context, uriString: String): Triple<String, String, String>? {
        val parsed = Uri.parse(uriString)
        val scheme = parsed.scheme.orEmpty().lowercase(Locale.ROOT)
        if (scheme !in setOf("", "file", "content")) return null

        val retriever = MediaMetadataRetriever()
        return try {
            when (scheme) {
                "content" -> retriever.setDataSource(context, parsed)
                "file" -> retriever.setDataSource(parsed.path ?: return null)
                else -> retriever.setDataSource(uriString)
            }
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
            val artist = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))?.trim().orEmpty()
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
            if (title.isBlank() && artist.isBlank() && album.isBlank()) null
            else Triple(title, artist, album)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun persistCurrentPosition() {
        val state = _uiState.value
        if (state.mediaUri.isNotBlank() && state.durationMs > 0L) {
            PlaybackHistoryStore.savePosition(state.mediaUri, state.positionMs, state.durationMs)
        }
    }

    private fun ensureCaCertFile(context: Context): File? {
        val outFile = File(context.filesDir, CACERT_ASSET)
        if (outFile.exists() && outFile.length() > 0L) return outFile
        return runCatching {
            context.assets.open(CACERT_ASSET).use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            outFile
        }.onFailure { err ->
            MonolithDiagnostics.logError(TAG, "Failed to copy $CACERT_ASSET", err)
        }.getOrNull()
    }
}
