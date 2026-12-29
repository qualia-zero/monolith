package com.monolith.feature.explorer.sync

import android.content.Context
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Preview
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monolith.core.model.LocationType
import com.monolith.core.model.SyncActionType
import com.monolith.core.model.SyncConflictStrategy
import com.monolith.core.model.SyncDirection
import com.monolith.core.model.SyncRule
import com.monolith.core.model.SyncScheduleInterval
import com.monolith.core.model.ThemeMode
import com.monolith.core.ui.components.CornerMenuItem
import com.monolith.core.ui.components.MonolithCornerMenuOverlay
import com.monolith.core.ui.components.MonolithDialog
import com.monolith.core.ui.components.MonolithFilterChip
import com.monolith.core.ui.components.MonolithSwitch
import com.monolith.core.ui.components.monolithMenuBackdrop
import com.monolith.core.ui.haptics.MonolithHaptics
import com.monolith.core.ui.theme.LocalMonolithButtonShape
import com.monolith.core.ui.theme.LocalMonolithThemeMode
import com.monolith.core.vfs.FileTransferService
import com.monolith.core.vfs.GoogleDriveVfsProvider
import com.monolith.core.vfs.SmbConnectionStore
import com.monolith.core.vfs.SmbPathParser
import com.monolith.core.vfs.SyncEngine
import com.monolith.core.vfs.SyncPreviewResult
import com.monolith.core.vfs.SyncRuleStore
import com.monolith.core.vfs.SyncScheduler
import com.monolith.feature.explorer.MonolithToolDestination
import com.monolith.feature.explorer.MonolithToolStarMenu
import com.monolith.feature.explorer.archive.LocalPathPickerDialog
import com.monolith.feature.explorer.archive.LocalPickerMode
import com.monolith.feature.explorer.archive.LocalPickerRequest
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(
    onNavigateToFiles: () -> Unit,
    onNavigateToArchives: () -> Unit,
    onNavigateToStorage: () -> Unit,
    onNavigateToDownloader: () -> Unit,
    onSelectApps: () -> Unit,
    onNavigateToAi: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val defaultRootDir = remember { Environment.getExternalStorageDirectory().absolutePath }

    SyncRuleStore.init(context)
    val rules by SyncRuleStore.rules.collectAsState()

    var starMenuExpanded by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var starAnchorCenter by remember { mutableStateOf(Offset.Unspecified) }
    var menuAnchorCenter by remember { mutableStateOf(Offset.Unspecified) }

    var editingRule by remember { mutableStateOf<SyncRule?>(null) }
    var showEditorScreen by remember { mutableStateOf(false) }
    var deleteConfirmRule by remember { mutableStateOf<SyncRule?>(null) }
    var pickerRequest by remember { mutableStateOf<LocalPickerRequest?>(null) }

    var previewRule by remember { mutableStateOf<SyncRule?>(null) }
    var previewLoading by remember { mutableStateOf(false) }
    var previewResult by remember { mutableStateOf<SyncPreviewResult?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }

    val syncEngine = remember(context) { SyncEngine(context.applicationContext) }

    if (showEditorScreen) {
        SyncRuleEditorScreen(
            initialRule = editingRule,
            defaultRootDir = defaultRootDir,
            onOpenPicker = { request -> pickerRequest = request },
            onSave = { rule ->
                val saved = SyncRuleStore.upsertRule(context, rule)
                SyncScheduler.reschedule(context, saved)
                showEditorScreen = false
                editingRule = null
            },
            onBack = {
                showEditorScreen = false
                editingRule = null
            },
            modifier = modifier,
        )
        pickerRequest?.let { req ->
            LocalPathPickerDialog(
                request = req,
                defaultRootDir = defaultRootDir,
                onDismiss = { pickerRequest = null },
            )
        }
        return
    }

    BackHandler(enabled = starMenuExpanded || menuExpanded) {
        starMenuExpanded = false
        menuExpanded = false
    }

    BackHandler(enabled = !starMenuExpanded && !menuExpanded) {
        onNavigateToFiles()
    }

    val backgroundRecedeState = animateFloatAsState(
        targetValue = if (starMenuExpanded) 1f else 0f,
        label = "syncStarMenuRecede",
    )
    val cornerMenuRecedeState = animateFloatAsState(
        targetValue = if (menuExpanded) 1f else 0f,
        label = "syncCornerMenuRecede",
    )

    fun startPreview(rule: SyncRule) {
        previewRule = rule
        previewLoading = true
        previewResult = null
        previewError = null
        scope.launch {
            syncEngine.preview(rule)
                .onSuccess { res ->
                    previewLoading = false
                    previewResult = res
                }
                .onFailure { err ->
                    previewLoading = false
                    previewError = err.message ?: "Die Vorschau konnte nicht erstellt werden."
                }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { rootOrigin = it.positionInRoot() },
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .monolithMenuBackdrop(backgroundRecedeState, cornerMenuRecedeState),
            containerColor = if (LocalMonolithThemeMode.current == ThemeMode.OBSIDIAN) {
                Color.Transparent
            } else {
                MaterialTheme.colorScheme.background
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text("Synchronisation") },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                MonolithHaptics.monolithMenuOpen(context, view)
                                starMenuExpanded = !starMenuExpanded
                            },
                            modifier = Modifier.onGloballyPositioned { coords ->
                                if (!starMenuExpanded && !menuExpanded) {
                                    starAnchorCenter = coords.boundsInRoot().center - rootOrigin
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Sync,
                                contentDescription = "Monolith-Menü",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                MonolithHaptics.cornerMenuOpen(context, view)
                                menuExpanded = !menuExpanded
                            },
                            modifier = Modifier.onGloballyPositioned { coords ->
                                if (!starMenuExpanded && !menuExpanded) {
                                    menuAnchorCenter = coords.boundsInRoot().center - rootOrigin
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "Menü")
                        }
                    },
                )
            },
        ) { padding ->
            if (rules.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Sync,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp),
                    )
                    Text(
                        text = "Keine Synchronisationsregeln",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Lege eine Regel an, um lokale Ordner mit Google Drive oder SMB abzugleichen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Button(
                        shape = LocalMonolithButtonShape.current,
                        onClick = {
                            editingRule = null
                            showEditorScreen = true
                        },
                    ) {
                        Text("Neue Regel")
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items = rules, key = { it.id }) { rule ->
                        SyncRuleCard(
                            rule = rule,
                            defaultRootDir = defaultRootDir,
                            onToggleEnabled = { enabled ->
                                val updated = SyncRuleStore.upsertRule(context, rule.copy(enabled = enabled))
                                SyncScheduler.reschedule(context, updated)
                            },
                            onPreview = { startPreview(rule) },
                            onSyncNow = {
                                FileTransferService.enqueueSyncTask(context, rule)
                                scope.launch {
                                    snackbarHostState.showSnackbar("Synchronisation für „${rule.name}“ gestartet.")
                                }
                            },
                            onEdit = {
                                editingRule = rule
                                showEditorScreen = true
                            },
                            onDelete = { deleteConfirmRule = rule },
                        )
                    }
                }
            }
        }

        MonolithToolStarMenu(
            expanded = starMenuExpanded,
            anchorCenter = starAnchorCenter,
            anchorIcon = Icons.Outlined.Sync,
            activeDestination = MonolithToolDestination.SYNC,
            onSelectFiles = onNavigateToFiles,
            onSelectArchives = onNavigateToArchives,
            onSelectStorage = onNavigateToStorage,
            onSelectDownloader = onNavigateToDownloader,
            onSelectApps = onSelectApps,
            onSelectSync = { starMenuExpanded = false },
            onSelectAi = onNavigateToAi,
            onDismiss = { starMenuExpanded = false },
        )

        val cornerItems = buildList {
            add(
                CornerMenuItem(
                    id = "sync_new_rule",
                    label = "Neue Regel",
                    onClick = {
                        editingRule = null
                        showEditorScreen = true
                    },
                ),
            )
            if (rules.any { it.enabled }) {
                add(
                    CornerMenuItem(
                        id = "sync_run_all",
                        label = "Alle aktiven starten",
                        onClick = {
                            val active = rules.filter { it.enabled }
                            active.forEach { FileTransferService.enqueueSyncTask(context, it) }
                            scope.launch {
                                snackbarHostState.showSnackbar("${active.size} Synchronisationen gestartet.")
                            }
                        },
                    ),
                )
            }
            add(
                CornerMenuItem(
                    id = "sync_settings",
                    label = "App-Einstellungen",
                    onClick = onOpenSettings,
                ),
            )
        }

        MonolithCornerMenuOverlay(
            expanded = menuExpanded,
            anchorCenter = menuAnchorCenter,
            items = cornerItems,
            onDismiss = { menuExpanded = false },
        )
    }

    deleteConfirmRule?.let { rule ->
        MonolithDialog(
            onDismissRequest = { deleteConfirmRule = null },
            title = "Regel löschen",
            dismissLabel = "Abbrechen",
            onDismissClick = { deleteConfirmRule = null },
            confirmLabel = "Löschen",
            onConfirmClick = {
                deleteConfirmRule = null
                SyncScheduler.cancel(context, rule.id)
                SyncRuleStore.removeRule(context, rule.id)
            },
        ) {
            Text("Soll die Regel „${rule.name}“ wirklich gelöscht werden? Deine Dateien bleiben dabei erhalten.")
        }
    }

    previewRule?.let { rule ->
        MonolithDialog(
            onDismissRequest = {
                previewRule = null
                previewResult = null
                previewError = null
            },
            title = "Vorschau: ${rule.name}",
            dismissLabel = "Schließen",
            onDismissClick = {
                previewRule = null
                previewResult = null
                previewError = null
            },
            confirmLabel = "Starten",
            confirmEnabled = !previewLoading && previewError == null && (previewResult?.items?.isNotEmpty() == true),
            onConfirmClick = {
                previewRule = null
                previewResult = null
                FileTransferService.enqueueSyncTask(context, rule)
            },
        ) {
            when {
                previewLoading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Ordner werden verglichen…")
                    }
                }
                !previewError.isNullOrBlank() -> {
                    Text(
                        text = previewError!!,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                previewResult != null -> {
                    val items = previewResult!!.items
                    if (items.isEmpty()) {
                        Text("Beide Ordner sind bereits auf demselben Stand.")
                    } else {
                        val uploads = items.count {
                            it.action == SyncActionType.UPLOAD_NEW || it.action == SyncActionType.UPLOAD_UPDATE
                        }
                        val downloads = items.count {
                            it.action == SyncActionType.DOWNLOAD_NEW || it.action == SyncActionType.DOWNLOAD_UPDATE
                        }
                        val deletes = items.count {
                            it.action == SyncActionType.DELETE_LOCAL ||
                                it.action == SyncActionType.DELETE_REMOTE ||
                                it.deleteSourceAfterTransfer
                        }
                        val skipped = items.count { it.action == SyncActionType.CONFLICT_SKIP }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val summaryParts = buildList {
                                if (uploads > 0) add("$uploads hochladen")
                                if (downloads > 0) add("$downloads herunterladen")
                                if (deletes > 0) add("$deletes löschen")
                                if (skipped > 0) add("$skipped überspringen")
                            }
                            Text(
                                text = summaryParts.joinToString(" · ") + ".",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items.take(100).forEach { item ->
                                    val isDelete = item.action == SyncActionType.DELETE_LOCAL ||
                                        item.action == SyncActionType.DELETE_REMOTE
                                    val badgeColor = if (isDelete) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                    val (badgeIcon, badgeText) = when {
                                        item.deleteSourceAfterTransfer &&
                                            (item.action == SyncActionType.UPLOAD_NEW || item.action == SyncActionType.UPLOAD_UPDATE) ->
                                            Icons.Outlined.ArrowUpward to "Verschieben"
                                        item.deleteSourceAfterTransfer &&
                                            (item.action == SyncActionType.DOWNLOAD_NEW || item.action == SyncActionType.DOWNLOAD_UPDATE) ->
                                            Icons.Outlined.ArrowDownward to "Verschieben"
                                        item.action == SyncActionType.UPLOAD_NEW || item.action == SyncActionType.UPLOAD_UPDATE ->
                                            Icons.Outlined.ArrowUpward to "Hochladen"
                                        item.action == SyncActionType.DOWNLOAD_NEW || item.action == SyncActionType.DOWNLOAD_UPDATE ->
                                            Icons.Outlined.ArrowDownward to "Herunterladen"
                                        item.action == SyncActionType.DELETE_LOCAL -> null to "× Lokal löschen"
                                        item.action == SyncActionType.DELETE_REMOTE -> null to "× ${remoteShortLabel(rule.remotePath)} löschen"
                                        else -> null to "• Überspringen"
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        if (badgeIcon != null) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Icon(
                                                    imageVector = badgeIcon,
                                                    contentDescription = null,
                                                    tint = badgeColor,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                                Text(
                                                    text = badgeText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = badgeColor,
                                                )
                                            }
                                        } else {
                                            Text(
                                                text = badgeText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = badgeColor,
                                            )
                                        }
                                        Text(
                                            text = item.relativePath,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                if (items.size > 100) {
                                    Text(
                                        text = "…und ${items.size - 100} weitere Einträge.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SyncRuleCard(
    rule: SyncRule,
    defaultRootDir: String,
    onToggleEnabled: (Boolean) -> Unit,
    onPreview: () -> Unit,
    onSyncNow: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val remoteDisplay by produceState(
        initialValue = formatRemoteFallback(context, rule.remotePath),
        key1 = rule.remotePath,
    ) {
        value = resolveRemoteDisplayName(context, rule.remotePath)
    }
    val localDisplay = remember(rule.localPath, defaultRootDir) {
        formatLocalDisplay(rule.localPath, defaultRootDir)
    }
    val directionIcon = when (rule.direction) {
        SyncDirection.UPLOAD_ONLY -> Icons.Outlined.CloudUpload
        SyncDirection.DOWNLOAD_ONLY -> Icons.Outlined.Download
        SyncDirection.TWO_WAY -> Icons.Outlined.SyncAlt
    }
    val remoteShort = remoteShortLabel(rule.remotePath)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = directionIcon,
                    contentDescription = null,
                    tint = if (rule.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = rule.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                MonolithSwitch(
                    checked = rule.enabled,
                    onCheckedChange = onToggleEnabled,
                )
            }

            // Symmetrische Pfad-Zeile mit mittig zentriertem Richtungs-Icon
            val directionArrowIcon = when (rule.direction) {
                SyncDirection.UPLOAD_ONLY -> Icons.AutoMirrored.Outlined.ArrowForward
                SyncDirection.DOWNLOAD_ONLY -> Icons.AutoMirrored.Filled.ArrowBack
                SyncDirection.TWO_WAY -> Icons.Outlined.SyncAlt
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = localDisplay,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = directionArrowIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = remoteDisplay,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Start,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            // Kleine Status-Badges
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SyncMetaBadge {
                    when (rule.direction) {
                        SyncDirection.UPLOAD_ONLY -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "Lokal",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = remoteShort,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        SyncDirection.DOWNLOAD_ONLY -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = remoteShort,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "Lokal",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        SyncDirection.TWO_WAY -> Text(
                            text = "Zwei-Wege",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (rule.direction != SyncDirection.TWO_WAY && rule.deleteSourceAfterSync) {
                    SyncMetaBadge("Verschieben")
                } else if (rule.deleteMissing) {
                    SyncMetaBadge(
                        when (rule.direction) {
                            SyncDirection.UPLOAD_ONLY -> "Fehlende in $remoteShort löschen"
                            SyncDirection.DOWNLOAD_ONLY -> "Fehlende lokal löschen"
                            SyncDirection.TWO_WAY -> "Löschungen übernehmen"
                        },
                    )
                }
                SyncMetaBadge(scheduleLabel(rule.scheduleInterval))
            }

            // Einzeiliger Status
            val statusText = if (rule.lastSyncMs > 0L) {
                val formatted = remember(rule.lastSyncMs) {
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.GERMAN)
                        .format(Date(rule.lastSyncMs))
                }
                if (rule.lastError.isNotBlank()) {
                    "Fehler ($formatted): ${rule.lastError}"
                } else {
                    "Zuletzt ($formatted): ${rule.lastResultSummary}"
                }
            } else {
                "Noch nicht ausgeführt."
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (rule.lastError.isNotBlank()) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPreview, shape = LocalMonolithButtonShape.current) {
                        Icon(Icons.Outlined.Preview, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Vorschau")
                    }
                    Button(onClick = onSyncNow, shape = LocalMonolithButtonShape.current) {
                        Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Starten")
                    }
                }
                Row {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Bearbeiten", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = "Löschen",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncMetaBadge(text: String) {
    SyncMetaBadge {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SyncMetaBadge(content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
    ) {
        Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)) {
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SyncRuleEditorScreen(
    initialRule: SyncRule?,
    defaultRootDir: String,
    onOpenPicker: (LocalPickerRequest) -> Unit,
    onSave: (SyncRule) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var name by remember(initialRule) { mutableStateOf(initialRule?.name.orEmpty()) }
    var localPath by remember(initialRule) { mutableStateOf(initialRule?.localPath.orEmpty()) }
    var remotePath by remember(initialRule) { mutableStateOf(initialRule?.remotePath.orEmpty()) }
    var direction by remember(initialRule) { mutableStateOf(initialRule?.direction ?: SyncDirection.UPLOAD_ONLY) }
    var conflictStrategy by remember(initialRule) {
        mutableStateOf(initialRule?.conflictStrategy ?: SyncConflictStrategy.NEWEST_WINS)
    }
    var scheduleInterval by remember(initialRule) {
        mutableStateOf(initialRule?.scheduleInterval ?: SyncScheduleInterval.MANUAL)
    }
    var deleteSourceAfterSync by remember(initialRule) {
        mutableStateOf(initialRule?.deleteSourceAfterSync ?: false)
    }
    var deleteMissing by remember(initialRule) { mutableStateOf(initialRule?.deleteMissing ?: false) }
    var includeSubfolders by remember(initialRule) { mutableStateOf(initialRule?.includeSubfolders ?: true) }
    var ignoreHidden by remember(initialRule) { mutableStateOf(initialRule?.ignoreHidden ?: true) }
    var wifiOnly by remember(initialRule) { mutableStateOf(initialRule?.wifiOnly ?: true) }
    var showAdvanced by remember { mutableStateOf(false) }

    val remoteDisplay by produceState(
        initialValue = if (remotePath.isBlank()) "" else formatRemoteFallback(context, remotePath),
        key1 = remotePath,
    ) {
        value = if (remotePath.isBlank()) "" else resolveRemoteDisplayName(context, remotePath)
    }
    val localDisplay = remember(localPath, defaultRootDir) {
        if (localPath.isBlank()) "" else formatLocalDisplay(localPath, defaultRootDir)
    }

    val remoteShort = remoteShortLabel(remotePath)
    val isOneWay = direction == SyncDirection.UPLOAD_ONLY || direction == SyncDirection.DOWNLOAD_ONLY
    val isRemoteValid = remotePath.startsWith("gdrive://") || remotePath.startsWith("smb://")
    val isLocalValid = localPath.isNotBlank() && !localPath.startsWith("gdrive://") && !localPath.startsWith("smb://")
    val canSave = isLocalValid && isRemoteValid

    BackHandler(onBack = onBack)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (LocalMonolithThemeMode.current == ThemeMode.OBSIDIAN) {
            Color.Transparent
        } else {
            MaterialTheme.colorScheme.background
        },
        topBar = {
            TopAppBar(
                title = { Text(if (initialRule == null) "Neue Regel" else "Regel bearbeiten") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück")
                    }
                },
                actions = {
                    TextButton(
                        enabled = canSave,
                        shape = LocalMonolithButtonShape.current,
                        onClick = {
                            val remoteType = if (remotePath.startsWith("smb://")) {
                                LocationType.SMB
                            } else {
                                LocationType.GOOGLE_DRIVE
                            }
                            val effectiveName = name.trim().ifBlank {
                                File(localPath).name.ifBlank { "Synchronisation" }
                            }
                            onSave(
                                SyncRule(
                                    id = initialRule?.id ?: UUID.randomUUID().toString(),
                                    name = effectiveName,
                                    localPath = localPath.trim(),
                                    remotePath = remotePath.trim(),
                                    remoteLocationType = remoteType,
                                    direction = direction,
                                    conflictStrategy = conflictStrategy,
                                    deleteMissing = if (isOneWay && deleteSourceAfterSync) false else deleteMissing,
                                    deleteSourceAfterSync = if (isOneWay) deleteSourceAfterSync else false,
                                    includeSubfolders = includeSubfolders,
                                    ignoreHidden = ignoreHidden,
                                    wifiOnly = wifiOnly,
                                    scheduleInterval = scheduleInterval,
                                    enabled = initialRule?.enabled ?: true,
                                    lastSyncMs = initialRule?.lastSyncMs ?: 0L,
                                    lastResultSummary = initialRule?.lastResultSummary.orEmpty(),
                                    lastError = initialRule?.lastError.orEmpty(),
                                ),
                            )
                        },
                    ) {
                        Text("Speichern")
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
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Abschnitt 1: Ordner & Name
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Ordner",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    placeholder = { Text("z. B. Kamera-Backup") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                SyncFolderPickerRow(
                    title = "Lokaler Ordner",
                    value = localDisplay.ifBlank { "Nicht ausgewählt" },
                    isSet = isLocalValid,
                    onClick = {
                        onOpenPicker(
                            LocalPickerRequest(
                                mode = LocalPickerMode.SINGLE_DIRECTORY,
                                title = "Lokalen Ordner wählen",
                                initialDirectory = localPath.ifBlank { defaultRootDir },
                                onConfirm = { picked ->
                                    val chosen = picked.firstOrNull().orEmpty()
                                    if (chosen.isNotBlank() &&
                                        !chosen.startsWith("gdrive://") &&
                                        !chosen.startsWith("smb://")
                                    ) {
                                        localPath = chosen
                                    }
                                },
                            ),
                        )
                    },
                )
                SyncFolderPickerRow(
                    title = "Cloud- oder SMB-Ordner",
                    value = remoteDisplay.ifBlank { "Nicht ausgewählt" },
                    isSet = isRemoteValid,
                    onClick = {
                        onOpenPicker(
                            LocalPickerRequest(
                                mode = LocalPickerMode.SINGLE_DIRECTORY,
                                title = "Cloud-/SMB-Ordner wählen",
                                initialDirectory = remotePath.ifBlank { "gdrive://root" },
                                onConfirm = { picked ->
                                    val chosen = picked.firstOrNull().orEmpty()
                                    if (chosen.startsWith("gdrive://") || chosen.startsWith("smb://")) {
                                        remotePath = chosen
                                    }
                                },
                            ),
                        )
                    },
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

            // Abschnitt 2: Richtung & Verhalten
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Richtung",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SyncDirection.entries.forEach { entry ->
                        MonolithFilterChip(
                            selected = direction == entry,
                            shape = LocalMonolithButtonShape.current,
                            onClick = {
                                direction = entry
                                if (entry == SyncDirection.TWO_WAY) {
                                    deleteSourceAfterSync = false
                                }
                            },
                            label = {
                                when (entry) {
                                    SyncDirection.UPLOAD_ONLY -> Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text("Lokal")
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(remoteShort)
                                    }
                                    SyncDirection.DOWNLOAD_ONLY -> Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(remoteShort)
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text("Lokal")
                                    }
                                    SyncDirection.TWO_WAY -> Text("Zwei-Wege")
                                }
                            },
                        )
                    }
                }

                if (isOneWay) {
                    val moveTitle = if (direction == SyncDirection.UPLOAD_ONLY) {
                        "Lokale Dateien nach Upload löschen"
                    } else {
                        "Dateien in $remoteShort nach Download löschen"
                    }
                    SyncToggleRow(
                        title = moveTitle,
                        subtitle = "Verschiebt Dateien, statt sie zu kopieren. Gelöscht wird erst nach geprüfter Übertragung.",
                        checked = deleteSourceAfterSync,
                        onCheckedChange = { checked ->
                            deleteSourceAfterSync = checked
                            if (checked) deleteMissing = false
                        },
                    )
                }

                if (!(isOneWay && deleteSourceAfterSync)) {
                    val (deleteTitle, deleteSubtitle) = when (direction) {
                        SyncDirection.UPLOAD_ONLY ->
                            "Fehlende in $remoteShort löschen" to "Entfernt Dateien in $remoteShort, wenn sie lokal fehlen."
                        SyncDirection.DOWNLOAD_ONLY ->
                            "Fehlende lokale Dateien löschen" to "Entfernt lokale Dateien, wenn sie in $remoteShort fehlen."
                        SyncDirection.TWO_WAY ->
                            "Löschungen übernehmen" to "Entfernt Dateien auf der Gegenseite, wenn sie seit dem letzten Abgleich gelöscht wurden."
                    }
                    SyncToggleRow(
                        title = deleteTitle,
                        subtitle = deleteSubtitle,
                        checked = deleteMissing,
                        onCheckedChange = { deleteMissing = it },
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

            // Abschnitt 3: Zeitplan
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Zeitplan",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SyncScheduleInterval.entries.forEach { interval ->
                        MonolithFilterChip(
                            selected = scheduleInterval == interval,
                            shape = LocalMonolithButtonShape.current,
                            onClick = { scheduleInterval = interval },
                            label = { Text(scheduleLabel(interval)) },
                        )
                    }
                }
                if (scheduleInterval != SyncScheduleInterval.MANUAL) {
                    SyncToggleRow(
                        title = "Nur im WLAN",
                        subtitle = "Pausiert automatische Läufe bei mobilen Daten.",
                        checked = wifiOnly,
                        onCheckedChange = { wifiOnly = it },
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

            // Abschnitt 4: Erweitert (einklappbar)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvanced = !showAdvanced }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Erweiterte Optionen",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        imageVector = if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (showAdvanced) "Einklappen" else "Ausklappen",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                AnimatedVisibility(visible = showAdvanced) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Konfliktlösung", style = MaterialTheme.typography.bodyMedium)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SyncConflictStrategy.entries.forEach { strategy ->
                                    MonolithFilterChip(
                                        selected = conflictStrategy == strategy,
                                        shape = LocalMonolithButtonShape.current,
                                        onClick = { conflictStrategy = strategy },
                                        label = {
                                            Text(
                                                when (strategy) {
                                                    SyncConflictStrategy.NEWEST_WINS -> "Neuere gewinnt"
                                                    SyncConflictStrategy.LOCAL_WINS -> "Lokal gewinnt"
                                                    SyncConflictStrategy.REMOTE_WINS -> "$remoteShort gewinnt"
                                                    SyncConflictStrategy.SKIP -> "Überspringen"
                                                },
                                            )
                                        },
                                    )
                                }
                            }
                        }
                        SyncToggleRow(
                            title = "Unterordner einschließen",
                            checked = includeSubfolders,
                            onCheckedChange = { includeSubfolders = it },
                        )
                        SyncToggleRow(
                            title = "Versteckte Dateien ignorieren",
                            checked = ignoreHidden,
                            onCheckedChange = { ignoreHidden = it },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun SyncFolderPickerRow(
    title: String,
    value: String,
    isSet: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.FolderOpen,
                contentDescription = null,
                tint = if (isSet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isSet) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "Wählen",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun SyncToggleRow(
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

private fun formatLocalDisplay(path: String, defaultRootDir: String): String {
    val cleanRoot = defaultRootDir.trimEnd('/')
    return when {
        path == cleanRoot -> "Intern"
        path.startsWith("$cleanRoot/") -> "Intern/" + path.removePrefix("$cleanRoot/")
        else -> path
    }
}

private fun formatRemoteFallback(context: Context, remotePath: String): String {
    return when {
        remotePath == "gdrive://root" -> "Google Drive"
        remotePath.startsWith("gdrive://") -> "Google Drive"
        remotePath.startsWith("smb://") -> {
            val parsed = SmbPathParser.parse(remotePath) ?: return "SMB"
            val server = SmbConnectionStore.getServer(context, parsed.serverId)?.effectiveDisplayName() ?: "SMB"
            val parts = listOfNotNull(server, parsed.share, parsed.relativePath.takeIf { it.isNotBlank() })
            parts.joinToString("/")
        }
        else -> remotePath
    }
}

private suspend fun resolveRemoteDisplayName(context: Context, remotePath: String): String {
    if (remotePath == "gdrive://root") return "Google Drive"
    if (remotePath.startsWith("gdrive://")) {
        val node = runCatching { GoogleDriveVfsProvider(context.applicationContext).stat(remotePath) }.getOrNull()
        return if (node != null && node.name.isNotBlank()) {
            "Drive/${node.name}"
        } else {
            "Google Drive"
        }
    }
    return formatRemoteFallback(context, remotePath)
}

private fun remoteShortLabel(remotePath: String): String = when {
    remotePath.startsWith("smb://") -> "SMB"
    remotePath.startsWith("gdrive://") -> "Drive"
    else -> "Cloud/SMB"
}

private fun scheduleLabel(interval: SyncScheduleInterval): String = when (interval) {
    SyncScheduleInterval.MANUAL -> "Manuell"
    SyncScheduleInterval.HOURLY -> "Stündlich"
    SyncScheduleInterval.EVERY_6_HOURS -> "Alle 6 Std."
    SyncScheduleInterval.DAILY -> "Täglich"
}
