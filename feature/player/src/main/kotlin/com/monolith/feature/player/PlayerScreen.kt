package com.monolith.feature.player

import android.graphics.Bitmap
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import com.monolith.core.ui.components.MonolithFilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.monolith.core.media.MpvEngine
import com.monolith.core.media.ThumbnailEngine
import com.monolith.core.model.MediaTrackType
import com.monolith.core.model.PlaybackUiState
import com.monolith.core.ui.components.MonolithDialog
import com.monolith.core.model.PlayerSettings
import com.monolith.core.model.ResumeMode
import com.monolith.core.ui.components.MonolithSwitch
import com.monolith.core.ui.theme.LocalMonolithButtonShape
import com.monolith.core.ui.theme.clearFocusOnTap
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val PlaybackSpeeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
private val SwipeMinDistance = 72.dp
private val SwipeEdgeExclusion = 24.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: PlaybackUiState,
    settings: PlayerSettings,
    isInPip: Boolean,
    controlsVisible: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    pendingResumePositionMs: Long?,
    onConfirmResume: (Long) -> Unit,
    onDismissResume: () -> Unit,
    onBack: () -> Unit,
    onEnterPip: () -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
) {
    var showSettingsSheet by remember { mutableStateOf(false) }

    if (state.isVideo) {
        VideoPlayerContent(
            state = state,
            useDoubleTapGesture = settings.useDoubleTapGesture,
            useSwipeNavigation = settings.useSwipeNavigation,
            isInPip = isInPip,
            controlsVisible = controlsVisible,
            onControlsVisibleChange = onControlsVisibleChange,
            onBack = onBack,
            onEnterPip = onEnterPip,
            onOpenSettings = { showSettingsSheet = true },
        )
    } else {
        AudioPlayerContent(
            state = state,
            onBack = onBack,
            onOpenSettings = { showSettingsSheet = true },
        )
    }

    if (pendingResumePositionMs != null && pendingResumePositionMs > 0L) {
        MonolithDialog(
            onDismissRequest = onDismissResume,
            title = "Wiedergabe fortsetzen",
            dismissLabel = "Von vorn",
            onDismissClick = onDismissResume,
            confirmLabel = "Fortsetzen",
            onConfirmClick = { onConfirmResume(pendingResumePositionMs) },
        ) {
            Text("Ab ${formatDuration(pendingResumePositionMs)} fortsetzen?")
        }
    }

    if (showSettingsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val initialPreload = remember { settings.preloadEnabled to settings.preloadLimitMb }
        val latestSettings by rememberUpdatedState(settings)
        ModalBottomSheet(
            onDismissRequest = {
                showSettingsSheet = false
                val currentPreload = latestSettings.preloadEnabled to latestSettings.preloadLimitMb
                if (currentPreload != initialPreload) {
                    MpvEngine.reloadCurrentMediaAtPosition()
                }
            },
            sheetState = sheetState,
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            PlayerSettingsSheetContent(
                state = state,
                settings = settings,
                onUpdateSettings = onUpdateSettings,
            )
        }
    }
}

@Composable
private fun VideoPlayerContent(
    state: PlaybackUiState,
    useDoubleTapGesture: Boolean,
    useSwipeNavigation: Boolean,
    isInPip: Boolean,
    controlsVisible: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val currentControlsVisible by rememberUpdatedState(controlsVisible)
    val currentOnControlsVisibleChange by rememberUpdatedState(onControlsVisibleChange)
    val currentState by rememberUpdatedState(state)

    LaunchedEffect(controlsVisible, state.isPlaying, isInPip) {
        if (controlsVisible && state.isPlaying && !isInPip) {
            delay(3500L)
            onControlsVisibleChange(false)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isInPip, useDoubleTapGesture) {
                detectTapGestures(
                    onTap = {
                        if (!isInPip) {
                            currentOnControlsVisibleChange(!currentControlsVisible)
                        }
                    },
                    onDoubleTap = if (useDoubleTapGesture && !isInPip) {
                        { offset ->
                            when {
                                offset.x < size.width / 3f -> MpvEngine.seekBy(-10_000L)
                                offset.x > size.width * 2f / 3f -> MpvEngine.seekBy(10_000L)
                                else -> MpvEngine.togglePlayPause()
                            }
                        }
                    } else {
                        null
                    },
                )
            }
            .pointerInput(isInPip, useSwipeNavigation) {
                if (!useSwipeNavigation || isInPip) return@pointerInput
                val edge = SwipeEdgeExclusion.toPx()
                val minDistance = SwipeMinDistance.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Leave the screen edges to the system back gesture.
                    if (down.position.x < edge || down.position.x > size.width - edge) return@awaitEachGesture
                    val dragStart = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                    } ?: return@awaitEachGesture
                    var end = dragStart.position
                    val completed = horizontalDrag(dragStart.id) { change ->
                        end = change.position
                        change.consume()
                    }
                    val delta = end - down.position
                    if (!completed || abs(delta.x) < minDistance || abs(delta.x) <= abs(delta.y)) {
                        return@awaitEachGesture
                    }
                    if (delta.x < 0f) {
                        if (currentState.hasNext) MpvEngine.skipNext()
                    } else if (currentState.hasPrevious) {
                        MpvEngine.skipPrevious(restartFirst = false)
                    }
                }
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                SurfaceView(context).apply {
                    holder.addCallback(
                        object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) {
                                MpvEngine.onSurfaceCreated(holder.surface)
                            }

                            override fun surfaceChanged(
                                holder: SurfaceHolder,
                                format: Int,
                                width: Int,
                                height: Int,
                            ) {
                                MpvEngine.onSurfaceChanged(width, height)
                            }

                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                MpvEngine.onSurfaceDestroyed()
                            }
                        },
                    )
                }
            },
        )

        if (state.isBuffering && !isInPip) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (state.errorMessage != null && !isInPip) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                shape = RoundedCornerShape(12.dp),
                color = Color.Black.copy(alpha = 0.8f),
            ) {
                Text(
                    text = state.errorMessage.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !isInPip,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent),
                            ),
                        )
                        .statusBarsPadding()
                        .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Zurück",
                            tint = Color.White,
                        )
                    }
                    Text(
                        text = state.title.ifBlank { "Video" },
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                    )
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Einstellungen",
                            tint = Color.White,
                        )
                    }
                }

                // Bottom controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)),
                            ),
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SeekBarRow(
                        positionMs = state.positionMs,
                        durationMs = state.durationMs,
                        cacheDurationSec = state.cacheDurationSec,
                        showBufferIndicator = isNetworkUri(state.mediaUri),
                        timeTextColor = Color.White,
                        isDarkSurface = true,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    TransportControlsRow(
                        isPlaying = state.isPlaying,
                        hasPrevious = state.hasPrevious,
                        hasNext = state.hasNext,
                        iconTint = Color.White,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioPlayerContent(
    state: PlaybackUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    var artwork by remember(state.mediaUri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(state.mediaUri) {
        artwork = if (state.mediaUri.isNotBlank()) {
            ThumbnailEngine.loadMediaThumbnail(context, state.mediaUri, isVideo = false)
        } else {
            null
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Wiedergabe",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Zurück",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Einstellungen",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 280.dp)
                        .fillMaxWidth(0.75f)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            width = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(12.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = artwork
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(64.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = state.title.ifBlank { "Unbekannter Titel" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )

                val subtitle = listOf(state.artist, state.album)
                    .filter { it.isNotBlank() }
                    .joinToString(" • ")
                if (subtitle.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }

                if (state.isBuffering) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (state.errorMessage != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = state.errorMessage.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                SeekBarRow(
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    cacheDurationSec = state.cacheDurationSec,
                    showBufferIndicator = isNetworkUri(state.mediaUri),
                    timeTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    isDarkSurface = isSystemInDarkTheme(),
                )

                Spacer(modifier = Modifier.height(12.dp))

                TransportControlsRow(
                    isPlaying = state.isPlaying,
                    hasPrevious = state.hasPrevious,
                    hasNext = state.hasNext,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                )

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBarRow(
    positionMs: Long,
    durationMs: Long,
    cacheDurationSec: Double,
    showBufferIndicator: Boolean,
    timeTextColor: Color,
    isDarkSurface: Boolean,
) {
    val safeDuration = durationMs.coerceAtLeast(0L)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val currentFraction = if (isDragging) {
        dragFraction
    } else if (safeDuration > 0L) {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val bufferedFraction = if (!isDragging && showBufferIndicator && safeDuration > 0L && cacheDurationSec > 0.0) {
        ((positionMs + (cacheDurationSec * 1000.0)).toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val displayPosMs = if (isDragging) (dragFraction * safeDuration).toLong() else positionMs
    val primaryColor = MaterialTheme.colorScheme.primary
    val activeTrackColor = if (safeDuration > 0L) primaryColor else primaryColor.copy(alpha = 0.4f)
    val bufferedTrackColor = if (isDarkSurface) {
        lerp(primaryColor, Color.Black, 0.28f)
    } else {
        lerp(primaryColor, Color.White, 0.50f)
    }
    val unbufferedTrackColor = if (isDarkSurface) {
        Color.White.copy(alpha = 0.22f)
    } else {
        timeTextColor.copy(alpha = 0.18f)
    }
    val thumbSize = if (isDragging) 16.dp else 12.dp

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = currentFraction,
            onValueChange = { fraction ->
                isDragging = true
                dragFraction = fraction
            },
            onValueChangeFinished = {
                if (safeDuration > 0L) {
                    MpvEngine.seekTo((dragFraction * safeDuration).toLong())
                }
                isDragging = false
            },
            enabled = safeDuration > 0L,
            colors = SliderDefaults.colors(
                thumbColor = Color.Transparent,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
                disabledThumbColor = Color.Transparent,
                disabledActiveTrackColor = Color.Transparent,
                disabledInactiveTrackColor = Color.Transparent,
            ),
            thumb = {
                // Invisible anchor so track Canvas draws track and thumb with identical centerY.
                Spacer(modifier = Modifier.size(width = 1.dp, height = 24.dp))
            },
            track = {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp),
                ) {
                    val trackHeightPx = 4.dp.toPx()
                    val thumbRadiusPx = thumbSize.toPx() / 2f
                    val centerY = size.height / 2f
                    val startX = thumbRadiusPx
                    val endX = (size.width - thumbRadiusPx).coerceAtLeast(startX)
                    val span = endX - startX

                    // Base unbuffered track
                    drawLine(
                        color = unbufferedTrackColor,
                        start = Offset(startX, centerY),
                        end = Offset(endX, centerY),
                        strokeWidth = trackHeightPx,
                        cap = StrokeCap.Round,
                    )

                    // Buffered / preload track (seamless, no gap or border)
                    if (bufferedFraction > currentFraction && span > 0f) {
                        val bufferedEndX = startX + span * bufferedFraction.coerceIn(0f, 1f)
                        drawLine(
                            color = bufferedTrackColor,
                            start = Offset(startX, centerY),
                            end = Offset(bufferedEndX, centerY),
                            strokeWidth = trackHeightPx,
                            cap = StrokeCap.Round,
                        )
                    }

                    // Active playback track
                    val activeEndX = startX + span * currentFraction.coerceIn(0f, 1f)
                    if (currentFraction > 0f && span > 0f) {
                        drawLine(
                            color = activeTrackColor,
                            start = Offset(startX, centerY),
                            end = Offset(activeEndX, centerY),
                            strokeWidth = trackHeightPx,
                            cap = StrokeCap.Round,
                        )
                    }

                    // Circular thumb centered exactly on the track
                    drawCircle(
                        color = activeTrackColor,
                        radius = thumbRadiusPx,
                        center = Offset(activeEndX, centerY),
                    )
                }
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatDuration(displayPosMs),
                style = MaterialTheme.typography.labelSmall,
                color = timeTextColor,
            )
            Text(
                text = formatDuration(safeDuration),
                style = MaterialTheme.typography.labelSmall,
                color = timeTextColor,
            )
        }
    }
}

@Composable
private fun TransportControlsRow(
    isPlaying: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    iconTint: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = { MpvEngine.skipPrevious() },
            enabled = hasPrevious,
        ) {
            Icon(
                imageVector = Icons.Default.SkipPrevious,
                contentDescription = "Vorheriger Titel",
                tint = if (hasPrevious) iconTint else iconTint.copy(alpha = 0.35f),
            )
        }

        IconButton(onClick = { MpvEngine.seekBy(-10_000L) }) {
            Icon(
                imageVector = Icons.Default.Replay10,
                contentDescription = "10 Sekunden zurück",
                tint = iconTint,
            )
        }

        FilledIconButton(
            onClick = { MpvEngine.togglePlayPause() },
            modifier = Modifier.size(56.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Abspielen",
                modifier = Modifier.size(32.dp),
            )
        }

        IconButton(onClick = { MpvEngine.seekBy(10_000L) }) {
            Icon(
                imageVector = Icons.Default.Forward10,
                contentDescription = "10 Sekunden vor",
                tint = iconTint,
            )
        }

        IconButton(
            onClick = { MpvEngine.skipNext() },
            enabled = hasNext,
        ) {
            Icon(
                imageVector = Icons.Default.SkipNext,
                contentDescription = "Nächster Titel",
                tint = if (hasNext) iconTint else iconTint.copy(alpha = 0.35f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerSettingsSheetContent(
    state: PlaybackUiState,
    settings: PlayerSettings,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
) {
    val audioTracks = remember(state.tracks) {
        state.tracks.filter { it.type == MediaTrackType.AUDIO }
    }
    val subtitleTracks = remember(state.tracks) {
        state.tracks.filter { it.type == MediaTrackType.SUBTITLE }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clearFocusOnTap()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Player-Einstellungen",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )

        // Speed selector
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Wiedergabegeschwindigkeit",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PlaybackSpeeds.forEach { speed ->
                    val selected = kotlin.math.abs(state.speed - speed) < 0.01f
                    MonolithFilterChip(
                        selected = selected,
                        shape = LocalMonolithButtonShape.current,
                        onClick = { MpvEngine.setSpeed(speed) },
                        label = { Text("${speed}x") },
                    )
                }
            }
        }

        // Audio tracks
        if (audioTracks.isNotEmpty()) {
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Audiospur",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    audioTracks.forEach { track ->
                        val label = buildTrackLabel(track.id, track.title, track.language)
                        MonolithFilterChip(
                            selected = track.isSelected,
                            shape = LocalMonolithButtonShape.current,
                            onClick = { MpvEngine.selectAudioTrack(track.id) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }

        // Subtitle tracks
        if (subtitleTracks.isNotEmpty()) {
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Untertitel",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val noneSelected = subtitleTracks.none { it.isSelected }
                    MonolithFilterChip(
                        selected = noneSelected,
                        shape = LocalMonolithButtonShape.current,
                        onClick = { MpvEngine.selectSubtitleTrack(-1) },
                        label = { Text("Aus") },
                    )
                    subtitleTracks.forEach { track ->
                        val label = buildTrackLabel(track.id, track.title, track.language)
                        MonolithFilterChip(
                            selected = track.isSelected,
                            shape = LocalMonolithButtonShape.current,
                            onClick = { MpvEngine.selectSubtitleTrack(track.id) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }

        HorizontalDivider()
        SettingsToggleRow(
            title = "Hardware-Dekodierung",
            checked = settings.useHwDecoding,
            onCheckedChange = { checked ->
                MpvEngine.setHwDecoding(checked)
            },
        )
        SettingsToggleRow(
            title = "Hintergrundwiedergabe",
            checked = settings.useBackgroundPlay,
            onCheckedChange = { checked ->
                onUpdateSettings { it.copy(useBackgroundPlay = checked) }
            },
        )
        SettingsToggleRow(
            title = "Bild-in-Bild (PiP)",
            checked = settings.usePipMode,
            onCheckedChange = { checked ->
                onUpdateSettings { it.copy(usePipMode = checked) }
            },
        )
        SettingsToggleRow(
            title = "Gestensteuerung",
            checked = settings.useDoubleTapGesture,
            onCheckedChange = { checked ->
                onUpdateSettings { it.copy(useDoubleTapGesture = checked) }
            },
        )
        SettingsToggleRow(
            title = "Durch Wischen blättern",
            checked = settings.useSwipeNavigation,
            onCheckedChange = { checked ->
                onUpdateSettings { it.copy(useSwipeNavigation = checked) }
            },
        )
        var preloadDraft by remember(settings.preloadLimitMb) {
            mutableStateOf(settings.preloadLimitMb.toString())
        }
        SettingsToggleRow(
            title = "Vorausladen",
            checked = settings.preloadEnabled,
            onCheckedChange = { checked ->
                MpvEngine.setPreload(checked, settings.preloadLimitMb)
            },
        )
        if (settings.preloadEnabled) {
            val focusManager = LocalFocusManager.current
            val keyboardController = LocalSoftwareKeyboardController.current
            OutlinedTextField(
                value = preloadDraft,
                onValueChange = { raw ->
                    val digitsOnly = raw.filter { it.isDigit() }
                    preloadDraft = digitsOnly
                    val parsed = digitsOnly.toIntOrNull()
                    if (parsed != null) {
                        MpvEngine.setPreload(true, parsed)
                    }
                },
                placeholder = { Text("128") },
                suffix = { Text("MB") },
                supportingText = { Text("Größe in MB; 0 = unbegrenzt.") },
                trailingIcon = if (settings.preloadLimitMb != 128) {
                    {
                        IconButton(
                            onClick = {
                                preloadDraft = "128"
                                MpvEngine.setPreload(true, 128)
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.RestartAlt,
                                contentDescription = "Auf Standardwert zurücksetzen",
                            )
                        }
                    }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    },
                ),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        HorizontalDivider()
        var showResetConfirm by remember { mutableStateOf(false) }
        OutlinedButton(
            onClick = { showResetConfirm = true },
            shape = LocalMonolithButtonShape.current,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Player-Einstellungen zurücksetzen")
        }
        if (showResetConfirm) {
            MonolithDialog(
                onDismissRequest = { showResetConfirm = false },
                title = "Player-Einstellungen zurücksetzen",
                dismissLabel = "Abbrechen",
                onDismissClick = { showResetConfirm = false },
                confirmLabel = "Zurücksetzen",
                onConfirmClick = {
                    showResetConfirm = false
                    val defaults = PlayerSettings()
                    onUpdateSettings { defaults }
                    MpvEngine.setSpeed(1.0f)
                    MpvEngine.setHwDecoding(defaults.useHwDecoding)
                    MpvEngine.setSubtitlesEnabled(defaults.subtitlesEnabled)
                    MpvEngine.setSubtitleSize(defaults.subtitleSize)
                    MpvEngine.setPreload(defaults.preloadEnabled, defaults.preloadLimitMb)
                },
            ) {
                Text(
                    "Alle Player-Einstellungen werden auf den Standard zurückgesetzt. Der Wiedergabeverlauf bleibt erhalten.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
        )
        MonolithSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

private fun buildTrackLabel(id: Int, title: String, language: String): String {
    val parts = listOf(title, language).filter { it.isNotBlank() }
    return if (parts.isNotEmpty()) parts.joinToString(" • ") else "Spur $id"
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun isNetworkUri(uri: String): Boolean {
    val lower = uri.trim().lowercase(Locale.ROOT)
    if (lower.isEmpty() || lower.startsWith("/") || lower.startsWith("file:") || lower.startsWith("content:")) {
        return false
    }
    return lower.contains("://")
}
