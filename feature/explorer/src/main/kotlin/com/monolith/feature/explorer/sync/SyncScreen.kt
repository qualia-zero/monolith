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
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Preview
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.monolith.core.model.SyncActionType
import com.monolith.core.model.SyncConflictStrategy
import com.monolith.core.model.SyncRule
import com.monolith.core.model.SyncScheduleInterval
import com.monolith.core.model.ThemeMode
import com.monolith.core.model.locationTypeForPath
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
                        text = "Lege eine Regel an, um zwei beliebige Ordner miteinander abzugleichen.",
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
                        val toTarget = items.count {
                            it.action == SyncActionType.COPY_TO_TARGET_NEW ||
                                it.action == SyncActionType.COPY_TO_TARGET_UPDATE
                        }
                        val toSource = items.count {
                            it.action == SyncActionType.COPY_TO_SOURCE_NEW ||
                                it.action == SyncActionType.COPY_TO_SOURCE_UPDATE
                        }
                        val moved = items.count {
                            it.action == SyncActionType.MOVE_IN_TARGET ||
                                it.action == SyncActionType.MOVE_IN_SOURCE
                        }
                        val deletes = items.count {
                            it.action == SyncActionType.DELETE_SOURCE ||
                                it.action == SyncActionType.DELETE_TARGET ||
                                it.deleteSourceAfterTransfer
                        }
                        val skipped = items.count { it.action == SyncActionType.CONFLICT_SKIP }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val summaryParts = buildList {
                                if (toTarget > 0) add("$toTarget zum Ziel")
                                if (toSource > 0) add("$toSource zur Quelle")
                                if (moved > 0) add("$moved verschoben")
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
                                    val isDelete = item.action == SyncActionType.DELETE_SOURCE ||
                                        item.action == SyncActionType.DELETE_TARGET
                                    val badgeColor = if (isDelete) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                    val (badgeIcon, badgeText) = when {
                                        item.action == SyncActionType.MOVE_IN_TARGET ->
                                            Icons.AutoMirrored.Outlined.DriveFileMove to "Im Ziel verschieben"
                                        item.action == SyncActionType.MOVE_IN_SOURCE ->
                                            Icons.AutoMirrored.Outlined.DriveFileMove to "In Quelle verschieben"
                                        item.deleteSourceAfterTransfer &&
                                            (item.action == SyncActionType.COPY_TO_TARGET_NEW ||
                                                item.action == SyncActionType.COPY_TO_TARGET_UPDATE) ->
                                            Icons.Outlined.ArrowUpward to "Verschieben"
                                        item.deleteSourceAfterTransfer &&
                                            (item.action == SyncActionType.COPY_TO_SOURCE_NEW ||
                                                item.action == SyncActionType.COPY_TO_SOURCE_UPDATE) ->
                                            Icons.Outlined.ArrowDownward to "Verschieben"
                                        item.action == SyncActionType.COPY_TO_TARGET_NEW ||
                                            item.action == SyncActionType.COPY_TO_TARGET_UPDATE ->
                                            Icons.Outlined.ArrowUpward to "Zum Ziel"
                                        item.action == SyncActionType.COPY_TO_SOURCE_NEW ||
                                            item.action == SyncActionType.COPY_TO_SOURCE_UPDATE ->
                                            Icons.Outlined.ArrowDownward to "Zur Quelle"
                                        item.action == SyncActionType.DELETE_SOURCE -> null to "× Quelle löschen"
                                        item.action == SyncActionType.DELETE_TARGET -> null to "× Ziel löschen"
                                        else -> null to "• Überspringen"
                                    }
                                    val displayPath = if (!item.fromRelativePath.isNullOrBlank()) {
                                        "${item.fromRelativePath} → ${item.relativePath}"
                                    } else {
                                        item.relativePath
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
                                            text = displayPath,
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
    val sourceDisplay by produceState(
        initialValue = formatPathFallback(context, rule.sourcePath, defaultRootDir),
        key1 = rule.sourcePath,
    ) {
        value = resolvePathDisplayName(context, rule.sourcePath, defaultRootDir)
    }
    val targetDisplay by produceState(
        initialValue = formatPathFallback(context, rule.targetPath, defaultRootDir),
        key1 = rule.targetPath,
    ) {
        value = resolvePathDisplayName(context, rule.targetPath, defaultRootDir)
    }
    val headerIcon = if (rule.twoWay) Icons.Outlined.SyncAlt else Icons.Outlined.Sync
    val directionArrowIcon = if (rule.twoWay) {
        Icons.Outlined.SyncAlt
    } else {
        Icons.AutoMirrored.Outlined.ArrowForward
    }
    val sourceShort = pathShortLabel(rule.sourcePath)
    val targetShort = pathShortLabel(rule.targetPath)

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
                    imageVector = headerIcon,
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

            // Symmetrische Quelle -> Ziel Zeile
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = sourceDisplay,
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
                    text = targetDisplay,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Start,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            // Status-Badges
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SyncMetaBadge {
                    if (rule.twoWay) {
                        Text(
                            text = "Zwei-Wege",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = sourceShort,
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
                                text = targetShort,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (!rule.twoWay && rule.deleteSourceAfterSync) {
                    SyncMetaBadge("Verschieben")
                } else if (rule.deleteMissing) {
                    SyncMetaBadge(
                        if (rule.twoWay) "Löschungen übernehmen" else "Fehlende im Ziel löschen",
                    )
                }
                SyncMetaBadge(scheduleLabel(rule.scheduleInterval))
            }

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
    var sourcePath by remember(initialRule) { mutableStateOf(initialRule?.sourcePath.orEmpty()) }
    var targetPath by remember(initialRule) { mutableStateOf(initialRule?.targetPath.orEmpty()) }
    var twoWay by remember(initialRule) { mutableStateOf(initialRule?.twoWay ?: false) }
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
    var skipSmbHashCheck by remember(initialRule) { mutableStateOf(initialRule?.skipSmbHashCheck ?: false) }
    var wifiOnly by remember(initialRule) { mutableStateOf(initialRule?.wifiOnly ?: true) }
    var showAdvanced by remember { mutableStateOf(false) }

    val sourceDisplay by produceState(
        initialValue = if (sourcePath.isBlank()) "" else formatPathFallback(context, sourcePath, defaultRootDir),
        key1 = sourcePath,
    ) {
        value = if (sourcePath.isBlank()) "" else resolvePathDisplayName(context, sourcePath, defaultRootDir)
    }
    val targetDisplay by produceState(
        initialValue = if (targetPath.isBlank()) "" else formatPathFallback(context, targetPath, defaultRootDir),
        key1 = targetPath,
    ) {
        value = if (targetPath.isBlank()) "" else resolvePathDisplayName(context, targetPath, defaultRootDir)
    }

    val isSamePath = sourcePath.isNotBlank() && sourcePath == targetPath
    val usesSmb = sourcePath.startsWith("smb://") || targetPath.startsWith("smb://")
    val canSave = sourcePath.isNotBlank() && targetPath.isNotBlank() && !isSamePath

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
                            val effectiveName = name.trim().ifBlank {
                                sourceDisplay.substringAfterLast('/').ifBlank { "Synchronisation" }
                            }
                            val sPath = sourcePath.trim()
                            val tPath = targetPath.trim()
                            onSave(
                                SyncRule(
                                    id = initialRule?.id ?: UUID.randomUUID().toString(),
                                    name = effectiveName,
                                    sourcePath = sPath,
                                    targetPath = tPath,
                                    sourceLocationType = locationTypeForPath(sPath),
                                    targetLocationType = locationTypeForPath(tPath),
                                    twoWay = twoWay,
                                    conflictStrategy = conflictStrategy,
                                    deleteMissing = if (!twoWay && deleteSourceAfterSync) false else deleteMissing,
                                    deleteSourceAfterSync = if (twoWay) false else deleteSourceAfterSync,
                                    includeSubfolders = includeSubfolders,
                                    ignoreHidden = ignoreHidden,
                                    skipSmbHashCheck = if (usesSmb) skipSmbHashCheck else false,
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
            // Abschnitt 1: Name, Quelle & Ziel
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
                    title = "Quelle",
                    value = sourceDisplay.ifBlank { "Nicht ausgewählt" },
                    isSet = sourcePath.isNotBlank(),
                    onClick = {
                        onOpenPicker(
                            LocalPickerRequest(
                                mode = LocalPickerMode.SINGLE_DIRECTORY,
                                title = "Quellordner wählen",
                                initialDirectory = sourcePath.ifBlank { defaultRootDir },
                                onConfirm = { picked ->
                                    val chosen = picked.firstOrNull().orEmpty()
                                    if (chosen.isNotBlank()) sourcePath = chosen
                                },
                            ),
                        )
                    },
                )
                if (sourcePath.isNotBlank() || targetPath.isNotBlank()) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(
                            onClick = {
                                val tmp = sourcePath
                                sourcePath = targetPath
                                targetPath = tmp
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SwapVert,
                                contentDescription = "Quelle und Ziel tauschen",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                SyncFolderPickerRow(
                    title = "Ziel",
                    value = targetDisplay.ifBlank { "Nicht ausgewählt" },
                    isSet = targetPath.isNotBlank(),
                    onClick = {
                        onOpenPicker(
                            LocalPickerRequest(
                                mode = LocalPickerMode.SINGLE_DIRECTORY,
                                title = "Zielordner wählen",
                                initialDirectory = targetPath.ifBlank { defaultRootDir },
                                onConfirm = { picked ->
                                    val chosen = picked.firstOrNull().orEmpty()
                                    if (chosen.isNotBlank()) targetPath = chosen
                                },
                            ),
                        )
                    },
                )
                if (isSamePath) {
                    Text(
                        text = "Quelle und Ziel dürfen nicht identisch sein.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

            // Abschnitt 2: Abgleich-Verhalten
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Verhalten",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                SyncToggleRow(
                    title = "Beide Richtungen abgleichen",
                    subtitle = "Übernimmt Änderungen und neue Dateien aus beiden Ordnern.",
                    checked = twoWay,
                    onCheckedChange = { checked ->
                        twoWay = checked
                        if (checked) deleteSourceAfterSync = false
                    },
                )

                if (!twoWay) {
                    SyncToggleRow(
                        title = "Dateien in der Quelle nach Übertragung löschen",
                        subtitle = "Verschiebt Dateien ins Ziel, statt sie zu kopieren. Gelöscht wird erst nach geprüfter Übertragung.",
                        checked = deleteSourceAfterSync,
                        onCheckedChange = { checked ->
                            deleteSourceAfterSync = checked
                            if (checked) deleteMissing = false
                        },
                    )
                }

                if (twoWay || !deleteSourceAfterSync) {
                    val (deleteTitle, deleteSubtitle) = if (twoWay) {
                        "Löschungen übernehmen" to "Entfernt Dateien auf der Gegenseite, wenn sie seit dem letzten Abgleich gelöscht wurden."
                    } else {
                        "Fehlende Dateien im Ziel löschen" to "Entfernt Dateien im Zielordner, wenn sie in der Quelle nicht mehr vorhanden sind."
                    }
                    SyncToggleRow(
                        title = deleteTitle,
                        subtitle = deleteSubtitle,
                        checked = deleteMissing,
                        onCheckedChange = { deleteMissing = it },
                    )
                }

                if (usesSmb) {
                    SyncToggleRow(
                        title = "Hashvergleich für SMB überspringen",
                        subtitle = "Vergleicht Dateien bei SMB nur über Größe und Zeitstempel statt über MD5-Hashes. Deutlich schneller bei vielen oder großen Dateien.",
                        checked = skipSmbHashCheck,
                        onCheckedChange = { skipSmbHashCheck = it },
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
                                                    SyncConflictStrategy.SOURCE_WINS -> "Quelle gewinnt"
                                                    SyncConflictStrategy.TARGET_WINS -> "Ziel gewinnt"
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

private fun formatPathFallback(context: Context, path: String, defaultRootDir: String): String {
    val cleanRoot = defaultRootDir.trimEnd('/')
    return when {
        path == "gdrive://root" -> "Google Drive"
        path.startsWith("gdrive://") -> "Google Drive"
        path.startsWith("smb://") -> {
            val parsed = SmbPathParser.parse(path) ?: return "SMB"
            val server = SmbConnectionStore.getServer(context, parsed.serverId)?.effectiveDisplayName() ?: "SMB"
            val parts = listOfNotNull(server, parsed.share, parsed.relativePath.takeIf { it.isNotBlank() })
            parts.joinToString("/")
        }
        path == cleanRoot -> "Intern"
        path.startsWith("$cleanRoot/") -> "Intern/" + path.removePrefix("$cleanRoot/")
        else -> path
    }
}

private suspend fun resolvePathDisplayName(context: Context, path: String, defaultRootDir: String): String {
    if (path == "gdrive://root") return "Google Drive"
    if (path.startsWith("gdrive://")) {
        val node = runCatching { GoogleDriveVfsProvider(context.applicationContext).stat(path) }.getOrNull()
        return if (node != null && node.name.isNotBlank()) {
            "Drive/${node.name}"
        } else {
            "Google Drive"
        }
    }
    return formatPathFallback(context, path, defaultRootDir)
}

private fun pathShortLabel(path: String): String = when {
    path.startsWith("smb://") -> "SMB"
    path.startsWith("gdrive://") -> "Drive"
    else -> "Lokal"
}

private fun scheduleLabel(interval: SyncScheduleInterval): String = when (interval) {
    SyncScheduleInterval.MANUAL -> "Manuell"
    SyncScheduleInterval.HOURLY -> "Stündlich"
    SyncScheduleInterval.EVERY_6_HOURS -> "Alle 6 Std."
    SyncScheduleInterval.DAILY -> "Täglich"
}
