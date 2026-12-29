package com.monolith.feature.explorer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import com.monolith.core.ui.components.MonolithFilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.monolith.core.common.AiSettingsStore
import com.monolith.core.common.AppSettingsStore
import com.monolith.core.common.AppUpdateCheckResult
import com.monolith.core.common.AppUpdateManager
import com.monolith.core.common.AppUpdateRelease
import com.monolith.core.common.FileAccessHistoryStore
import com.monolith.core.common.DefaultAppsStore
import com.monolith.core.common.FolderHiddenPrefsStore
import com.monolith.core.common.MonolithCachePaths
import com.monolith.core.vfs.GoogleDriveVfsProvider
import com.monolith.core.vfs.SmbVfsProvider
import com.monolith.core.media.MpvEngine
import com.monolith.core.media.PlaybackHistoryStore
import com.monolith.core.media.PlayerSettingsStore
import com.monolith.core.media.ThumbnailEngine
import com.monolith.core.model.AppSettings
import com.monolith.core.model.PlayerSettings
import com.monolith.core.model.ResumeMode
import com.monolith.core.model.ThemeMode
import com.monolith.core.ui.components.MonolithDialog
import com.monolith.core.ui.components.MonolithSwitch
import com.monolith.core.ui.haptics.MonolithHaptics
import com.monolith.core.ui.theme.LocalMonolithButtonShape
import com.monolith.core.vfs.GoogleDriveAuthManager
import com.monolith.core.vfs.SmbConnectionStore
import com.monolith.core.vfs.SyncRuleStore
import com.monolith.core.vfs.SyncScheduler
import com.monolith.feature.explorer.downloader.DownloaderSettingsStore
import com.monolith.feature.explorer.update.UpdateAvailableDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onUpdateFound: (AppUpdateRelease) -> Unit = {},
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    AppSettingsStore.init(context)
    PlayerSettingsStore.init(context)
    FileAccessHistoryStore.init(context)
    val appSettings by AppSettingsStore.settings.collectAsState()
    val settings by PlayerSettingsStore.settings.collectAsState()
    val fileAccessHistory by FileAccessHistoryStore.history.collectAsState()

    var showHapticsSubmenu by remember { mutableStateOf(false) }

    BackHandler(enabled = showHapticsSubmenu) {
        showHapticsSubmenu = false
    }

    BackHandler(enabled = !showHapticsSubmenu) {
        onBack()
    }

    if (showHapticsSubmenu) {
        HapticsSubmenuScreen(
            appSettings = appSettings,
            onBack = {
                showHapticsSubmenu = false
            },
            modifier = modifier,
        )
        return
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (com.monolith.core.ui.theme.LocalMonolithThemeMode.current == ThemeMode.OBSIDIAN) {
            androidx.compose.ui.graphics.Color.Transparent
        } else {
            MaterialTheme.colorScheme.background
        },
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                title = { Text("Einstellungen") },
                navigationIcon = {
                    IconButton(onClick = {
                        onBack()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Zurück",
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Design",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    MonolithFilterChip(
                        selected = appSettings.themeMode == mode,
                        shape = LocalMonolithButtonShape.current,
                        onClick = {
                            AppSettingsStore.update { it.copy(themeMode = mode) }
                        },
                        label = {
                            Text(
                                when (mode) {
                                    ThemeMode.SYSTEM -> "System"
                                    ThemeMode.LIGHT -> "Hell"
                                    ThemeMode.DARK -> "Dunkel"
                                    ThemeMode.CYBER_PHOSPHOR -> "Phosphor"
                                    ThemeMode.OBSIDIAN -> "Obsidian"
                                },
                            )
                        },
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Haptik",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                HapticToggleRow(
                    title = "Haptisches Feedback",
                    subtitle = "Alle taktilen Effekte in der App.",
                    checked = appSettings.hapticsEnabled,
                    onCheckedChange = { enabled ->
                        AppSettingsStore.update { it.copy(hapticsEnabled = enabled) }
                    },
                )
                if (appSettings.hapticsEnabled) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showHapticsSubmenu = true
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Haptik-Details",
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = "Einzelne Aktionen fein einstellen.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = "Öffnen",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            Text(
                text = "Untertitel",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Untertitel anzeigen",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "Untertitel standardmäßig ein- oder ausblenden.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                MonolithSwitch(
                    checked = settings.subtitlesEnabled,
                    onCheckedChange = { enabled ->
                        MpvEngine.setSubtitlesEnabled(enabled)
                    },
                )
            }

            if (settings.subtitlesEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Untertitelgröße",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = "${settings.subtitleSize.roundToInt()} pt",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Slider(
                        value = settings.subtitleSize.coerceIn(12f, 48f),
                        onValueChange = { size ->
                            MpvEngine.setSubtitleSize(size)
                        },
                        valueRange = 12f..48f,
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            Text(
                text = "Wiedergabe fortsetzen",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResumeMode.entries.forEach { mode ->
                    MonolithFilterChip(
                        selected = settings.resumeMode == mode,
                        shape = LocalMonolithButtonShape.current,
                        onClick = {
                            PlayerSettingsStore.update { it.copy(resumeMode = mode) }
                        },
                        label = {
                            Text(
                                when (mode) {
                                    ResumeMode.ASK -> "Fragen"
                                    ResumeMode.ALWAYS -> "Immer"
                                    ResumeMode.NEVER -> "Nie"
                                },
                            )
                        },
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            var cacheRefreshTick by remember { mutableIntStateOf(0) }
            var showClearDownloadsConfirm by remember { mutableStateOf(false) }
            val cachedBytes by produceState(initialValue = 0L, cacheRefreshTick) {
                value = withContext(Dispatchers.IO) {
                    val shareDir = File(context.cacheDir, "shared_drive")
                    val smbPreviewDir = File(context.cacheDir, "smb_preview")
                    folderSizeBytes(shareDir) + folderSizeBytes(smbPreviewDir)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Cloud-Downloads",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Heruntergeladene Cloud-Dateien (${formatCacheSize(cachedBytes)}).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { showClearDownloadsConfirm = true },
                    enabled = cachedBytes > 0L,
                    shape = LocalMonolithButtonShape.current,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Cloud-Downloads löschen")
                }
            }

            if (showClearDownloadsConfirm) {
                MonolithDialog(
                    onDismissRequest = { showClearDownloadsConfirm = false },
                    title = "Cloud-Downloads löschen",
                    dismissLabel = "Abbrechen",
                    onDismissClick = { showClearDownloadsConfirm = false },
                    confirmLabel = "Löschen",
                    onConfirmClick = {
                        showClearDownloadsConfirm = false
                        scope.launch(Dispatchers.IO) {
                            File(context.cacheDir, "shared_drive").deleteRecursively()
                            File(context.cacheDir, "smb_preview").deleteRecursively()
                            cacheRefreshTick++
                        }
                    },
                ) {
                    Text(
                        "Alle lokal heruntergeladenen Cloud-Dateien (${formatCacheSize(cachedBytes)}) werden gelöscht. Dateien in Google Drive bleiben erhalten.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            var appCacheRefreshTick by remember { mutableIntStateOf(0) }
            var showClearCacheConfirm by remember { mutableStateOf(false) }
            val appCacheBytes by produceState(initialValue = 0L, appCacheRefreshTick) {
                value = withContext(Dispatchers.IO) {
                    MonolithCachePaths.totalSizeBytes(context)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Cache",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Zwischengespeicherte Vorschaubilder, Ordnerstrukturen und Aufnahmedaten (${formatCacheSize(appCacheBytes)}).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { showClearCacheConfirm = true },
                    shape = LocalMonolithButtonShape.current,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Cache leeren")
                }
            }

            if (showClearCacheConfirm) {
                MonolithDialog(
                    onDismissRequest = { showClearCacheConfirm = false },
                    title = "Cache leeren",
                    dismissLabel = "Abbrechen",
                    onDismissClick = { showClearCacheConfirm = false },
                    confirmLabel = "Leeren",
                    onConfirmClick = {
                        showClearCacheConfirm = false
                        scope.launch(Dispatchers.IO) {
                            ThumbnailEngine.clearAllCaches(context)
                            GoogleDriveVfsProvider(context).invalidateCache(null)
                            SmbVfsProvider(context).invalidateCache(null)
                            CaptureDateExtractor.clearCache(context)
                            MonolithCachePaths.clearAll(context)
                            appCacheRefreshTick++
                        }
                    },
                ) {
                    Text(
                        "Alle zwischengespeicherten Vorschaubilder, Ordnerstrukturen und Aufnahmedaten (${formatCacheSize(appCacheBytes)}) werden gelöscht und bei Bedarf neu geladen. Downloads und Nutzungsverlauf bleiben erhalten.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            var showResetUsageConfirm by remember { mutableStateOf(false) }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Nutzungsverlauf",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                OutlinedButton(
                    onClick = { showResetUsageConfirm = true },
                    shape = LocalMonolithButtonShape.current,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Nutzungsverlauf zurücksetzen")
                }
            }

            if (showResetUsageConfirm) {
                MonolithDialog(
                    onDismissRequest = { showResetUsageConfirm = false },
                    title = "Nutzungsverlauf zurücksetzen",
                    dismissLabel = "Abbrechen",
                    onDismissClick = { showResetUsageConfirm = false },
                    confirmLabel = "Zurücksetzen",
                    onConfirmClick = {
                        showResetUsageConfirm = false
                        FileAccessHistoryStore.clearAll()
                    },
                ) {
                    Text(
                        "Alle gespeicherten Zugriffszeitstempel für die Sortierung nach Nutzung werden gelöscht.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            var showResetConfirm by remember { mutableStateOf(false) }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "App-Einstellungen",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                OutlinedButton(
                    onClick = { showResetConfirm = true },
                    shape = LocalMonolithButtonShape.current,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("App-Einstellungen zurücksetzen")
                }
            }

            if (showResetConfirm) {
                MonolithDialog(
                    onDismissRequest = { showResetConfirm = false },
                    title = "App-Einstellungen zurücksetzen",
                    dismissLabel = "Abbrechen",
                    onDismissClick = { showResetConfirm = false },
                    confirmLabel = "Zurücksetzen",
                    onConfirmClick = {
                        showResetConfirm = false
                        AppSettingsStore.update { AppSettings() }
                        AiSettingsStore.init(context)
                        AiSettingsStore.resetAll()
                        val defaultPlayer = PlayerSettings()
                        PlayerSettingsStore.update { defaultPlayer }
                        MpvEngine.setSpeed(1.0f)
                        MpvEngine.setSubtitleSize(defaultPlayer.subtitleSize)
                        MpvEngine.setSubtitlesEnabled(defaultPlayer.subtitlesEnabled)
                        MpvEngine.setHwDecoding(defaultPlayer.useHwDecoding)
                        MpvEngine.setPreload(defaultPlayer.preloadEnabled, defaultPlayer.preloadLimitMb)
                        PlaybackHistoryStore.init(context)
                        PlaybackHistoryStore.clearAll()
                        FolderHiddenPrefsStore.clearAll(context)
                        SmbConnectionStore.clearAll(context)
                        SyncRuleStore.init(context)
                        SyncScheduler.cancelAll(context, SyncRuleStore.rules.value)
                        SyncRuleStore.clearAll(context)
                        GoogleDriveAuthManager.clearAllLocalAccounts(context)
                        DownloaderSettingsStore.init(context)
                        DownloaderSettingsStore.resetToDefaults()
                    },
                ) {
                    Text(
                        "Alle Einstellungen werden auf den Standard zurückgesetzt. Deine Dateien bleiben erhalten.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            val defaultApps by DefaultAppsStore.associations.collectAsState()
            var showResetAllDefaultAppsConfirm by remember { mutableStateOf(false) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Standard-Apps",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (defaultApps.isNotEmpty()) {
                    TextButton(
                        shape = LocalMonolithButtonShape.current,
                        onClick = { showResetAllDefaultAppsConfirm = true },
                    ) {
                        Text("Zurücksetzen")
                    }
                }
            }

            if (defaultApps.isEmpty()) {
                Text(
                    text = "Keine Standard-Apps festgelegt. Wähle beim Öffnen einer Datei „Immer“, um einen Dateityp fest zuzuordnen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                defaultApps.forEach { assoc ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = ".${assoc.extension.uppercase()}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            Text(
                                text = assoc.handlerLabel,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        IconButton(
                            onClick = { DefaultAppsStore.removeForExtension(assoc.extension) },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Zurücksetzen",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (showResetAllDefaultAppsConfirm) {
                MonolithDialog(
                    onDismissRequest = { showResetAllDefaultAppsConfirm = false },
                    title = "Standard-Apps zurücksetzen",
                    dismissLabel = "Abbrechen",
                    onDismissClick = { showResetAllDefaultAppsConfirm = false },
                    confirmLabel = "Zurücksetzen",
                    onConfirmClick = {
                        showResetAllDefaultAppsConfirm = false
                        DefaultAppsStore.clearAll()
                    },
                ) {
                    val countText = if (defaultApps.size == 1) {
                        "Die gespeicherte Standard-App-Zuordnung wird entfernt."
                    } else {
                        "Alle ${defaultApps.size} gespeicherten Standard-App-Zuordnungen werden entfernt."
                    }
                    Text(
                        text = "$countText Beim nächsten Öffnen wird wieder nachgefragt.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            val packageInfo = remember(context) {
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            }
            val versionName = packageInfo?.versionName ?: "–"
            val versionCode = if (packageInfo != null) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    packageInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    packageInfo.versionCode.toLong()
                }
            } else {
                0L
            }
            val scope = rememberCoroutineScope()
            var isCheckingUpdate by remember { mutableStateOf(false) }
            var updateStatusMessage by remember { mutableStateOf<String?>(null) }
            var availableUpdate by remember { mutableStateOf<AppUpdateRelease?>(null) }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Updates",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                HapticToggleRow(
                    title = "Automatisch suchen",
                    checked = appSettings.autoCheckUpdates,
                    onCheckedChange = { enabled ->
                        AppSettingsStore.update { it.copy(autoCheckUpdates = enabled) }
                    },
                )
                OutlinedButton(
                    onClick = {
                        if (!isCheckingUpdate) {
                            isCheckingUpdate = true
                            updateStatusMessage = null
                            scope.launch {
                                val result = AppUpdateManager.checkForUpdate(context, versionName)
                                isCheckingUpdate = false
                                when (result) {
                                    is AppUpdateCheckResult.UpdateAvailable -> {
                                        onUpdateFound(result.release)
                                        availableUpdate = result.release
                                    }
                                    is AppUpdateCheckResult.UpToDate -> {
                                        updateStatusMessage = "Monolith ist aktuell."
                                    }
                                    is AppUpdateCheckResult.Failed -> {
                                        updateStatusMessage = result.message
                                    }
                                }
                            }
                        }
                    },
                    enabled = !isCheckingUpdate,
                    shape = LocalMonolithButtonShape.current,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (isCheckingUpdate) "Suche…" else "Nach Updates suchen")
                }
                if (!updateStatusMessage.isNullOrBlank()) {
                    Text(
                        text = updateStatusMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Über Monolith",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Version $versionName (Build $versionCode)",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = context.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            availableUpdate?.let { release ->
                UpdateAvailableDialog(
                    release = release,
                    currentVersion = versionName,
                    onDismiss = { availableUpdate = null },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HapticsSubmenuScreen(
    appSettings: AppSettings,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (com.monolith.core.ui.theme.LocalMonolithThemeMode.current == ThemeMode.OBSIDIAN) {
            androidx.compose.ui.graphics.Color.Transparent
        } else {
            MaterialTheme.colorScheme.background
        },
        topBar = {
            TopAppBar(
                title = { Text("Haptik-Details") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Zurück",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HapticToggleRow(
                title = "Ordner öffnen",
                checked = appSettings.hapticFolderOpen,
                onCheckedChange = { enabled ->
                    AppSettingsStore.update { it.copy(hapticFolderOpen = enabled) }
                    if (enabled) MonolithHaptics.folderOpen(context, view)
                },
            )
            HapticToggleRow(
                title = "Monolith-Menü öffnen",
                checked = appSettings.hapticMonolithMenuOpen,
                onCheckedChange = { enabled ->
                    AppSettingsStore.update { it.copy(hapticMonolithMenuOpen = enabled) }
                    if (enabled) MonolithHaptics.monolithMenuOpen(context, view)
                },
            )
            HapticToggleRow(
                title = "Gedrückthalten",
                checked = appSettings.hapticDragLift,
                onCheckedChange = { enabled ->
                    AppSettingsStore.update { it.copy(hapticDragLift = enabled) }
                    if (enabled) MonolithHaptics.dragLift(view)
                },
            )
            HapticToggleRow(
                title = "Schalter umlegen",
                checked = appSettings.hapticSwitchToggle,
                onCheckedChange = { enabled ->
                    AppSettingsStore.update { it.copy(hapticSwitchToggle = enabled) }
                },
            )
            HapticToggleRow(
                title = "Pfad-Navigation",
                checked = appSettings.hapticPathChipNav,
                onCheckedChange = { enabled ->
                    AppSettingsStore.update { it.copy(hapticPathChipNav = enabled) }
                    if (enabled) MonolithHaptics.pathChipNav(context, view)
                },
            )
            HapticToggleRow(
                title = "3-Punkte-Menü öffnen",
                checked = appSettings.hapticCornerMenuOpen,
                onCheckedChange = { enabled ->
                    AppSettingsStore.update { it.copy(hapticCornerMenuOpen = enabled) }
                    if (enabled) MonolithHaptics.cornerMenuOpen(context, view)
                },
            )
            HapticToggleRow(
                title = "Datei öffnen",
                checked = appSettings.hapticLaunchItem,
                onCheckedChange = { enabled ->
                    AppSettingsStore.update { it.copy(hapticLaunchItem = enabled) }
                    if (enabled) MonolithHaptics.launchItem(context)
                },
            )
            HapticToggleRow(
                title = "Aktualisieren",
                checked = appSettings.hapticPullRefresh,
                onCheckedChange = { enabled ->
                    AppSettingsStore.update { it.copy(hapticPullRefresh = enabled) }
                    if (enabled) MonolithHaptics.refreshDetent(context, view)
                },
            )
        }
    }
}

private fun folderSizeBytes(dir: File): Long {
    if (!dir.exists()) return 0L
    if (dir.isFile) return dir.length()
    return dir.listFiles()?.sumOf { folderSizeBytes(it) } ?: 0L
}

private fun formatCacheSize(bytes: Long): String {
    return when {
        bytes <= 0L -> "0 KB"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format(java.util.Locale.GERMAN, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}

@Composable
private fun HapticToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        MonolithSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
