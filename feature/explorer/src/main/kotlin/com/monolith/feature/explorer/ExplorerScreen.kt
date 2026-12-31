package com.monolith.feature.explorer

import android.app.Activity
import android.content.Intent
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.monolith.core.common.AppSettingsStore
import com.monolith.core.common.FileAccessHistoryStore
import com.monolith.core.common.FolderHiddenPrefsStore
import com.monolith.core.media.MpvEngine
import com.monolith.core.media.ThumbnailEngine
import com.monolith.core.model.FileCategory
import com.monolith.core.model.LocationType
import com.monolith.core.model.SortBy
import com.monolith.core.model.SortOrder
import com.monolith.core.model.ThemeMode
import com.monolith.core.model.VfsNode
import com.monolith.core.model.ViewMode
import com.monolith.core.ui.components.CornerMenuItem
import com.monolith.core.ui.components.MonolithCornerMenuOverlay
import com.monolith.core.ui.components.MonolithDialog
import com.monolith.core.ui.components.monolithMenuBackdrop
import com.monolith.core.ui.components.MonolithDialog
import com.monolith.core.ui.components.MonolithDialogOption
import com.monolith.core.ui.components.MonolithFilterChip
import com.monolith.core.ui.components.MonolithLoadingSpinner
import com.monolith.core.ui.components.MonolithRefreshIndicator
import com.monolith.core.ui.components.monolithSelectedRow
import com.monolith.core.ui.haptics.MonolithHaptics
import com.monolith.core.ui.theme.LocalMonolithButtonShape
import com.monolith.core.ui.theme.LocalMonolithThemeMode
import com.monolith.core.vfs.FileTransferService
import com.monolith.feature.explorer.archive.ArchiveEngine
import com.monolith.feature.explorer.archive.ArchiveToolMode
import com.monolith.core.vfs.GoogleDriveAuthManager
import com.monolith.core.vfs.GoogleDriveVfsProvider
import com.monolith.core.vfs.LocalVfsProvider
import com.monolith.core.vfs.SmbAuthRequiredException
import com.monolith.core.vfs.SmbConnectionStore
import com.monolith.core.vfs.SmbServerConfig
import com.monolith.core.vfs.SmbVfsProvider
import com.monolith.core.vfs.VfsProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ExplorerNavigationState(rootPath: String) {
    var activeLocation by mutableStateOf(LocationType.LOCAL)
    var activeLocalRootPath by mutableStateOf(rootPath)
    var localPath by mutableStateOf(rootPath)
    var driveStack by mutableStateOf(listOf("gdrive://root" to "Google Drive"))
    var activeSmbServerId by mutableStateOf<String?>(null)
    var smbStack by mutableStateOf<List<Pair<String, String>>>(emptyList())
}

@Composable
fun rememberExplorerNavigationState(
    rootPath: String = remember { Environment.getExternalStorageDirectory().absolutePath },
): ExplorerNavigationState {
    return remember(rootPath) { ExplorerNavigationState(rootPath) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExplorerScreen(
    hasStoragePermission: Boolean,
    onRequestStoragePermission: () -> Unit,
    onOpenMedia: (node: VfsNode, playlist: List<VfsNode>) -> Unit = { _, _ -> },
    onOpenImage: (node: VfsNode, imagePlaylist: List<VfsNode>) -> Unit = { _, _ -> },
    onOpenText: (node: VfsNode) -> Unit = {},
    onOpenOther: (node: VfsNode) -> Unit = {},
    onOpenWith: (node: VfsNode, siblings: List<VfsNode>) -> Unit = { _, _ -> },
    onOpenMiniPlayer: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenDownloader: () -> Unit = {},
    onOpenAiChat: (currentDirectory: String) -> Unit = {},
    onOpenArchiveTool: (initialArchivePath: String?, initialPackPaths: List<String>, initialMode: ArchiveToolMode?) -> Unit = { _, _, _ -> },
    onOpenStorageAnalysis: (rootPath: String) -> Unit = {},
    onSelectApps: () -> Unit = {},
    onSelectSync: () -> Unit = {},
    navState: ExplorerNavigationState = rememberExplorerNavigationState(),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val localProvider = remember { LocalVfsProvider() }
    val driveProvider = remember(context) { GoogleDriveVfsProvider(context.applicationContext) }
    val smbProvider = remember(context) { SmbVfsProvider(context.applicationContext) }
    val rootPath = remember { Environment.getExternalStorageDirectory().absolutePath }
    val externalVolumes = rememberExternalStorageVolumes(context)

    var activeLocation by navState::activeLocation
    var activeLocalRootPath by navState::activeLocalRootPath
    var localPath by navState::localPath
    var driveStack by navState::driveStack
    var activeSmbServerId by navState::activeSmbServerId
    var smbStack by navState::smbStack
    val activeExternalVolume = externalVolumes.firstOrNull { it.rootPath == activeLocalRootPath }

    var smbServers by remember { mutableStateOf(SmbConnectionStore.getServers(context)) }
    var smbAuthErrorServerId by remember { mutableStateOf<String?>(null) }
    var showAddStorageDialog by remember { mutableStateOf(false) }
    var showSmbConnectionDialog by remember { mutableStateOf(false) }
    var editingSmbConfig by remember { mutableStateOf<SmbServerConfig?>(null) }

    val activeSmbServer = remember(smbServers, activeSmbServerId) {
        smbServers.firstOrNull { it.id == activeSmbServerId }
    }

    LaunchedEffect(externalVolumes, activeLocalRootPath) {
        if (activeLocalRootPath != rootPath && externalVolumes.none { it.rootPath == activeLocalRootPath }) {
            activeLocalRootPath = rootPath
            localPath = rootPath
        }
    }
    val currentPath = when (activeLocation) {
        LocationType.GOOGLE_DRIVE -> driveStack.last().first
        LocationType.SMB -> smbStack.lastOrNull()?.first ?: activeSmbServer?.rootPath().orEmpty()
        else -> localPath
    }
    val activeProvider: VfsProvider = when (activeLocation) {
        LocationType.GOOGLE_DRIVE -> driveProvider
        LocationType.SMB -> smbProvider
        else -> localProvider
    }

    var signedInAccounts by remember { mutableStateOf(GoogleDriveAuthManager.getSignedInAccounts(context)) }
    var signedInEmail by remember { mutableStateOf(GoogleDriveAuthManager.getActiveEmail(context)) }
    var isLoading by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val signInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            GoogleDriveAuthManager.handleSignInResult(context, result.data)
                .onSuccess { email ->
                    signedInAccounts = GoogleDriveAuthManager.getSignedInAccounts(context)
                    signedInEmail = email
                    activeLocation = LocationType.GOOGLE_DRIVE
                    driveStack = listOf("gdrive://root" to email.substringBefore('@'))
                }
                .onFailure { err ->
                    scope.launch {
                        snackbarHostState.showSnackbar(err.message ?: "Google-Anmeldung fehlgeschlagen.")
                    }
                }
        }
    }

    var nodes by remember { mutableStateOf<List<VfsNode>>(emptyList()) }
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var hiddenPrefsVersion by remember { mutableIntStateOf(0) }
    val currentAncestors = when (activeLocation) {
        LocationType.GOOGLE_DRIVE -> driveStack.map { it.first }
        LocationType.SMB -> smbStack.map { it.first }
        else -> emptyList()
    }
    val showHidden = remember(currentPath, activeLocation, driveStack, smbStack, hiddenPrefsVersion) {
        FolderHiddenPrefsStore.isShowHidden(context, currentPath, currentAncestors)
    }
    AppSettingsStore.init(context)
    FileAccessHistoryStore.init(context)
    val appSettings by AppSettingsStore.settings.collectAsState()
    val fileAccessHistory by FileAccessHistoryStore.history.collectAsState()
    val sortBy = appSettings.explorerSortBy
    val sortOrder = appSettings.explorerSortOrder
    val viewMode = appSettings.explorerViewMode
    var menuExpanded by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var clipboardPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var isMoveOperation by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renameTargetNode by remember { mutableStateOf<VfsNode?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var shareCloudTarget by remember { mutableStateOf<VfsNode?>(null) }
    var isDownloadingForShare by remember { mutableStateOf(false) }
    var cacheVersionTick by remember { mutableIntStateOf(0) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var forceRefreshNextLoad by remember { mutableStateOf(false) }
    var silentRefreshNextLoad by remember { mutableStateOf(false) }
    var loadRequestSeq by remember { mutableIntStateOf(0) }
    val latestCurrentPath by rememberUpdatedState(currentPath)
    val latestActiveLocation by rememberUpdatedState(activeLocation)

    val playbackState by remember {
        MpvEngine.uiState
            .map { state ->
                MiniPlayerSummary(
                    mediaUri = state.mediaUri,
                    title = state.title,
                    artist = state.artist,
                    album = state.album,
                    isVideo = state.isVideo,
                    isPlaying = state.isPlaying,
                    isEnded = state.isEnded,
                )
            }
            .distinctUntilChanged()
    }.collectAsState(initial = MiniPlayerSummary())

    LaunchedEffect(Unit) {
        FileTransferService.events.collect { event ->
            val currentNormalized = latestCurrentPath.trimEnd('/')
            val affectsCurrent = event.affectedPaths.any { affected ->
                val norm = affected.trimEnd('/')
                norm == currentNormalized ||
                    norm.startsWith("$currentNormalized/") ||
                    currentNormalized.startsWith("$norm/")
            }
            if (affectsCurrent) {
                when (latestActiveLocation) {
                    LocationType.GOOGLE_DRIVE -> driveProvider.invalidateCache(latestCurrentPath)
                    LocationType.SMB -> smbProvider.invalidateCache(latestCurrentPath)
                    else -> Unit
                }
                forceRefreshNextLoad = true
                silentRefreshNextLoad = true
                refreshTrigger++
            }
            cacheVersionTick++
            if (event.errorMessage != null) {
                snackbarHostState.showSnackbar(event.errorMessage ?: "Übertragung fehlgeschlagen.")
            }
        }
    }

    fun runFileOperation(
        onSuccess: () -> Unit = {},
        block: suspend () -> Result<Unit>,
    ) {
        scope.launch {
            block()
                .onSuccess {
                    onSuccess()
                    when (activeLocation) {
                        LocationType.GOOGLE_DRIVE -> driveProvider.invalidateCache(currentPath)
                        LocationType.SMB -> smbProvider.invalidateCache(currentPath)
                        else -> Unit
                    }
                    forceRefreshNextLoad = true
                    refreshTrigger++
                }
                .onFailure { error ->
                    snackbarHostState.showSnackbar(
                        error.message ?: "Vorgang fehlgeschlagen."
                    )
                }
        }
    }

    val canNavigateUp = when (activeLocation) {
        LocationType.GOOGLE_DRIVE -> driveStack.size > 1
        LocationType.SMB -> smbStack.size > 1
        else -> localPath != activeLocalRootPath
    }

    fun navigateUp() {
        when (activeLocation) {
            LocationType.GOOGLE_DRIVE -> {
                if (driveStack.size > 1) {
                    driveStack = driveStack.dropLast(1)
                }
            }
            LocationType.SMB -> {
                if (smbStack.size > 1) {
                    smbStack = smbStack.dropLast(1)
                }
            }
            else -> {
                localPath = localPath.substringBeforeLast('/', activeLocalRootPath).ifEmpty { activeLocalRootPath }
            }
        }
    }

    var starMenuExpanded by remember { mutableStateOf(false) }
    var selectionMenuExpanded by remember { mutableStateOf(false) }
    var starAnchorCenter by remember { mutableStateOf(Offset.Unspecified) }
    var menuAnchorCenter by remember { mutableStateOf(Offset.Unspecified) }
    var selectionMenuAnchorCenter by remember { mutableStateOf(Offset.Unspecified) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(selectedPaths.isEmpty()) {
        if (selectedPaths.isEmpty()) {
            selectionMenuExpanded = false
        }
    }

    BackHandler(enabled = starMenuExpanded || menuExpanded || selectionMenuExpanded) {
        starMenuExpanded = false
        menuExpanded = false
        selectionMenuExpanded = false
    }

    BackHandler(enabled = selectedPaths.isNotEmpty() || canNavigateUp) {
        if (selectedPaths.isNotEmpty()) {
            selectedPaths = emptySet()
        } else {
            navigateUp()
        }
    }

    LaunchedEffect(
        activeLocation,
        currentPath,
        showHidden,
        sortBy,
        sortOrder,
        hasStoragePermission,
        signedInEmail,
        activeSmbServerId,
        refreshTrigger,
    ) {
        val requestId = ++loadRequestSeq
        val ready = when (activeLocation) {
            LocationType.GOOGLE_DRIVE -> signedInEmail != null
            LocationType.SMB -> activeSmbServer != null && currentPath.isNotBlank()
            else -> hasStoragePermission
        }
        if (!ready) {
            nodes = emptyList()
            isLoading = false
            return@LaunchedEffect
        }
        val forceRefresh = forceRefreshNextLoad
        val silentRefresh = silentRefreshNextLoad
        forceRefreshNextLoad = false
        silentRefreshNextLoad = false
        isLoading = if (silentRefresh) {
            false
        } else {
            when (activeLocation) {
                LocationType.GOOGLE_DRIVE -> forceRefresh || !driveProvider.hasCachedList(currentPath, showHidden)
                LocationType.SMB -> forceRefresh || !smbProvider.hasCachedList(currentPath, showHidden)
                else -> false
            }
        }
        try {
            val raw = when (activeLocation) {
                LocationType.GOOGLE_DRIVE -> driveProvider.list(currentPath, showHidden, forceRefresh = forceRefresh)
                LocationType.SMB -> smbProvider.list(currentPath, showHidden, forceRefresh = forceRefresh)
                else -> activeProvider.list(currentPath, showHidden)
            }
            if (requestId != loadRequestSeq) return@LaunchedEffect
            smbAuthErrorServerId = null
            nodes = withContext(Dispatchers.Default) {
                sortVfsNodes(
                    nodes = raw,
                    sortBy = sortBy,
                    sortOrder = sortOrder,
                    dateTakenLookup = { CaptureDateExtractor.getCached(it) ?: it.dateTakenMs },
                    lastOpenedLookup = { path -> fileAccessHistory[path] ?: 0L },
                )
            }
            isLoading = false
        } catch (e: CancellationException) {
            throw e
        } catch (authErr: SmbAuthRequiredException) {
            if (requestId != loadRequestSeq) return@LaunchedEffect
            nodes = emptyList()
            isLoading = false
            smbAuthErrorServerId = authErr.serverId
        } catch (err: Exception) {
            if (requestId != loadRequestSeq) return@LaunchedEffect
            nodes = emptyList()
            isLoading = false
            snackbarHostState.showSnackbar(err.message ?: "Ordner konnte nicht geladen werden.")
        }
    }

    LaunchedEffect(fileAccessHistory, sortBy, sortOrder) {
        if (sortBy == SortBy.LAST_OPENED && nodes.isNotEmpty()) {
            nodes = withContext(Dispatchers.Default) {
                sortVfsNodes(
                    nodes = nodes,
                    sortBy = sortBy,
                    sortOrder = sortOrder,
                    dateTakenLookup = { CaptureDateExtractor.getCached(it) ?: it.dateTakenMs },
                    lastOpenedLookup = { path -> fileAccessHistory[path] ?: 0L },
                )
            }
        }
    }

    LaunchedEffect(sortBy, sortOrder, currentPath, nodes.size) {
        if (sortBy != SortBy.DATE_TAKEN || nodes.isEmpty()) return@LaunchedEffect
        val currentNodes = nodes
        val resolved = CaptureDateExtractor.resolveForNodes(context, currentNodes)
        if (resolved.isEmpty()) return@LaunchedEffect
        nodes = withContext(Dispatchers.Default) {
            sortVfsNodes(
                nodes = currentNodes,
                sortBy = sortBy,
                sortOrder = sortOrder,
                dateTakenLookup = { resolved[it.path] ?: CaptureDateExtractor.getCached(it) ?: it.dateTakenMs },
                lastOpenedLookup = { path -> fileAccessHistory[path] ?: 0L },
            )
        }
    }

    val selectedNodes = remember(nodes, selectedPaths) {
        nodes.filter { it.path in selectedPaths }
    }

    val offlineCachedPaths by produceState(
        initialValue = emptySet<String>(),
        key1 = nodes,
        key2 = cacheVersionTick,
    ) {
        value = withContext(Dispatchers.IO) {
            nodes.asSequence()
                .filter {
                    (it.locationType == LocationType.GOOGLE_DRIVE || it.locationType == LocationType.SMB) &&
                        CloudCacheManager.isNodeCached(context, it)
                }
                .map { it.path }
                .toSet()
        }
    }

    LaunchedEffect(canNavigateUp, selectedPaths.isNotEmpty()) {
        if (canNavigateUp || selectedPaths.isNotEmpty()) {
            starMenuExpanded = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned {
                val origin = it.positionInRoot()
                if ((origin - rootOrigin).getDistanceSquared() > 0.25f) {
                    rootOrigin = origin
                }
            },
    ) {
        val backgroundRecedeState = animateFloatAsState(
            targetValue = if (starMenuExpanded) 1f else 0f,
            label = "starMenuBackgroundRecede",
        )
        val cornerMenuRecedeState = animateFloatAsState(
            targetValue = if (menuExpanded || selectionMenuExpanded) 1f else 0f,
            label = "cornerMenuBackgroundRecede",
        )
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .monolithMenuBackdrop(backgroundRecedeState, cornerMenuRecedeState),
        containerColor = if (LocalMonolithThemeMode.current == ThemeMode.OBSIDIAN) {
            androidx.compose.ui.graphics.Color.Transparent
        } else {
            MaterialTheme.colorScheme.background
        },
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            if (selectedPaths.isNotEmpty()) {
                TopAppBar(
                    title = {
                        Text(
                            text = "${selectedPaths.size}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { selectedPaths = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = "Auswahl aufheben")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            selectedPaths = if (selectedPaths.size == nodes.size && nodes.isNotEmpty()) {
                                emptySet()
                            } else {
                                nodes.map { it.path }.toSet()
                            }
                        }) {
                            Icon(Icons.Outlined.SelectAll, contentDescription = "Alle auswählen")
                        }
                        IconButton(
                            onClick = {
                                MonolithHaptics.cornerMenuOpen(context, view)
                                selectionMenuExpanded = !selectionMenuExpanded
                            },
                            modifier = Modifier.onGloballyPositioned { coords ->
                                if (!selectionMenuExpanded && !starMenuExpanded) {
                                    val next = coords.boundsInRoot().center - rootOrigin
                                    if (selectionMenuAnchorCenter == Offset.Unspecified ||
                                        (next - selectionMenuAnchorCenter).getDistanceSquared() > 0.25f
                                    ) {
                                        selectionMenuAnchorCenter = next
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "Aktionen")
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            text = "Dateien",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                MonolithHaptics.monolithMenuOpen(context, view)
                                starMenuExpanded = !starMenuExpanded
                            },
                            modifier = Modifier.onGloballyPositioned { coords ->
                                if (!starMenuExpanded && !menuExpanded) {
                                    val next = coords.boundsInRoot().center - rootOrigin
                                    if (starAnchorCenter == androidx.compose.ui.geometry.Offset.Unspecified ||
                                        (next - starAnchorCenter).getDistanceSquared() > 0.25f
                                    ) {
                                        starAnchorCenter = next
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = when {
                                    activeLocation == LocationType.GOOGLE_DRIVE -> Icons.Outlined.CloudQueue
                                    activeLocation == LocationType.SMB -> Icons.Outlined.Dns
                                    activeExternalVolume?.kind == ExternalVolumeKind.USB -> Icons.Outlined.Usb
                                    activeExternalVolume?.kind == ExternalVolumeKind.SD_CARD -> Icons.Outlined.SdStorage
                                    else -> Icons.Outlined.FolderOpen
                                },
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
                                    val next = coords.boundsInRoot().center - rootOrigin
                                    if (menuAnchorCenter == androidx.compose.ui.geometry.Offset.Unspecified ||
                                        (next - menuAnchorCenter).getDistanceSquared() > 0.25f
                                    ) {
                                        menuAnchorCenter = next
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "Menü")
                        }
                    },
                )
            }
        },
        bottomBar = {
            val showMiniPlayer = playbackState.mediaUri.isNotBlank() && !playbackState.isEnded
            if (clipboardPaths.isNotEmpty() || showMiniPlayer) {
                Column(
                    modifier = if (!showMiniPlayer) Modifier.navigationBarsPadding() else Modifier,
                ) {
                    if (clipboardPaths.isNotEmpty()) {
                        ClipboardActionBar(
                            count = clipboardPaths.size,
                            isMoveOperation = isMoveOperation,
                            onPaste = {
                                val sources = clipboardPaths
                                val move = isMoveOperation
                                clipboardPaths = emptyList()
                                FileTransferService.enqueue(
                                    context = context,
                                    sources = sources,
                                    destinationDir = currentPath,
                                    isMove = move,
                                )
                            },
                            onCancel = { clipboardPaths = emptyList() },
                        )
                    }
                    if (showMiniPlayer) {
                        MiniPlayerBar(
                            mediaUri = playbackState.mediaUri,
                            title = playbackState.title.ifBlank { "Wiedergabe" },
                            subtitle = listOf(playbackState.artist, playbackState.album)
                                .filter { it.isNotBlank() }
                                .joinToString(" • "),
                            isVideo = playbackState.isVideo,
                            isPlaying = playbackState.isPlaying,
                            onOpen = onOpenMiniPlayer,
                            onTogglePlayPause = { MpvEngine.togglePlayPause() },
                            onStop = { MpvEngine.stopAndReset() },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            var draggingAccount by remember { mutableStateOf<String?>(null) }
            var dragOffsetX by remember { mutableFloatStateOf(0f) }
            val chipBounds = remember { mutableStateMapOf<String, Pair<Float, Float>>() }
            val currentAccounts by rememberUpdatedState(signedInAccounts)

            var draggingSmbId by remember { mutableStateOf<String?>(null) }
            var smbDragOffsetX by remember { mutableFloatStateOf(0f) }
            val smbChipBounds = remember { mutableStateMapOf<String, Pair<Float, Float>>() }
            val currentSmbServers by rememberUpdatedState(smbServers)

            val isInsideLocalSubfolder = activeLocation == LocationType.LOCAL &&
                localPath != activeLocalRootPath &&
                localPath.startsWith(activeLocalRootPath.trimEnd('/') + "/")
            val isInsideDriveSubfolder = activeLocation == LocationType.GOOGLE_DRIVE && driveStack.size > 1
            val isInsideSmbSubfolder = activeLocation == LocationType.SMB && smbStack.size > 1
            val isInsideSubfolder = isInsideLocalSubfolder || isInsideDriveSubfolder || isInsideSmbSubfolder

            val chipScrollState = rememberScrollState()
            LaunchedEffect(localPath, driveStack, smbStack, activeLocation, activeLocalRootPath) {
                if (isInsideSubfolder) {
                    chipScrollState.animateScrollTo(chipScrollState.maxValue)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(chipScrollState)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isInsideSubfolder) {
                    if (activeLocation == LocationType.LOCAL) {
                        val rootChipLabel = activeExternalVolume?.name ?: "Intern"
                        MonolithFilterChip(
                            selected = false,
                            shape = LocalMonolithButtonShape.current,
                            onClick = {
                                MonolithHaptics.pathChipNav(context, view)
                                localPath = activeLocalRootPath
                                selectedPaths = emptySet()
                            },
                            label = { Text(rootChipLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                        val rel = localPath.removePrefix(activeLocalRootPath.trimEnd('/')).trim('/')
                        val segments = rel.split('/').filter { it.isNotBlank() }
                        var accPath = activeLocalRootPath.trimEnd('/')
                        segments.forEachIndexed { idx, segment ->
                            accPath = "$accPath/$segment"
                            val target = accPath
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            MonolithFilterChip(
                                selected = idx == segments.lastIndex,
                                shape = LocalMonolithButtonShape.current,
                                onClick = {
                                    MonolithHaptics.pathChipNav(context, view)
                                    localPath = target
                                    selectedPaths = emptySet()
                                },
                                label = { Text(segment, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    } else if (activeLocation == LocationType.SMB) {
                        val rootLabel = activeSmbServer?.effectiveDisplayName() ?: "SMB"
                        MonolithFilterChip(
                            selected = false,
                            shape = LocalMonolithButtonShape.current,
                            onClick = {
                                MonolithHaptics.pathChipNav(context, view)
                                smbStack = smbStack.take(1)
                                selectedPaths = emptySet()
                            },
                            label = { Text(rootLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                        val subStack = smbStack.drop(1)
                        subStack.forEachIndexed { idx, (_, label) ->
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            MonolithFilterChip(
                                selected = idx == subStack.lastIndex,
                                shape = LocalMonolithButtonShape.current,
                                onClick = {
                                    MonolithHaptics.pathChipNav(context, view)
                                    smbStack = smbStack.take(idx + 2)
                                    selectedPaths = emptySet()
                                },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    } else {
                        val rootLabel = signedInEmail?.substringBefore('@') ?: "Google Drive"
                        MonolithFilterChip(
                            selected = false,
                            shape = LocalMonolithButtonShape.current,
                            onClick = {
                                MonolithHaptics.pathChipNav(context, view)
                                driveStack = driveStack.take(1)
                                selectedPaths = emptySet()
                            },
                            label = { Text(rootLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                        val subStack = driveStack.drop(1)
                        subStack.forEachIndexed { idx, (_, label) ->
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            MonolithFilterChip(
                                selected = idx == subStack.lastIndex,
                                shape = LocalMonolithButtonShape.current,
                                onClick = {
                                    MonolithHaptics.pathChipNav(context, view)
                                    driveStack = driveStack.take(idx + 2)
                                    selectedPaths = emptySet()
                                },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                } else {
                MonolithFilterChip(
                    selected = activeLocation == LocationType.LOCAL && activeLocalRootPath == rootPath,
                    shape = LocalMonolithButtonShape.current,
                    onClick = {
                        MonolithHaptics.pathChipNav(context, view)
                        activeLocation = LocationType.LOCAL
                        activeLocalRootPath = rootPath
                        localPath = rootPath
                        selectedPaths = emptySet()
                    },
                    label = { Text("Intern") },
                )
                externalVolumes.forEach { volume ->
                    MonolithFilterChip(
                        selected = activeLocation == LocationType.LOCAL && activeLocalRootPath == volume.rootPath,
                        shape = LocalMonolithButtonShape.current,
                        onClick = {
                            MonolithHaptics.pathChipNav(context, view)
                            activeLocation = LocationType.LOCAL
                            activeLocalRootPath = volume.rootPath
                            localPath = volume.rootPath
                            selectedPaths = emptySet()
                        },
                        label = {
                            Text(
                                text = volume.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
                signedInAccounts.forEach { email ->
                    key(email) {
                        val accountLabel = email.substringBefore('@')
                        val isDragging = draggingAccount == email
                        val dragScale by animateFloatAsState(
                            targetValue = if (isDragging) 1.07f else 1f,
                            label = "driveChipScale",
                        )
                        val canReorder = signedInAccounts.size > 1

                        Box(
                            modifier = Modifier
                                .zIndex(if (isDragging) 1f else 0f)
                                .onGloballyPositioned { coords ->
                                    chipBounds[email] = coords.positionInParent().x to coords.size.width.toFloat()
                                }
                                .graphicsLayer {
                                    translationX = if (isDragging) dragOffsetX else 0f
                                    scaleX = dragScale
                                    scaleY = dragScale
                                    alpha = if (isDragging) 0.92f else 1f
                                }
                                .pointerInput(email, canReorder) {
                                    if (!canReorder) return@pointerInput
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            MonolithHaptics.dragLift(view)
                                            draggingAccount = email
                                            dragOffsetX = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffsetX += dragAmount.x
                                            val list = currentAccounts
                                            val idx = list.indexOf(email)
                                            if (idx != -1) {
                                                val (myX, myW) = chipBounds[email] ?: return@detectDragGesturesAfterLongPress
                                                val draggedCenter = myX + (myW / 2f) + dragOffsetX

                                                var swapped = false
                                                if (idx < list.lastIndex) {
                                                    val nextEmail = list[idx + 1]
                                                    val (nextX, nextW) = chipBounds[nextEmail] ?: return@detectDragGesturesAfterLongPress
                                                    val nextCenter = nextX + (nextW / 2f)
                                                    if (draggedCenter > nextCenter) {
                                                        val updated = list.toMutableList().apply {
                                                            add(idx + 1, removeAt(idx))
                                                        }
                                                        signedInAccounts = updated
                                                        dragOffsetX -= (nextX - myX)
                                                        swapped = true
                                                    }
                                                }
                                                if (!swapped && idx > 0) {
                                                    val prevEmail = list[idx - 1]
                                                    val (prevX, prevW) = chipBounds[prevEmail] ?: return@detectDragGesturesAfterLongPress
                                                    val prevCenter = prevX + (prevW / 2f)
                                                    if (draggedCenter < prevCenter) {
                                                        val updated = list.toMutableList().apply {
                                                            add(idx - 1, removeAt(idx))
                                                        }
                                                        signedInAccounts = updated
                                                        dragOffsetX += (myX - prevX)
                                                    }
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            draggingAccount = null
                                            dragOffsetX = 0f
                                            GoogleDriveAuthManager.saveAccountOrder(context, currentAccounts)
                                        },
                                        onDragCancel = {
                                            draggingAccount = null
                                            dragOffsetX = 0f
                                        },
                                    )
                                },
                        ) {
                            MonolithFilterChip(
                                selected = activeLocation == LocationType.GOOGLE_DRIVE && signedInEmail == email,
                                shape = LocalMonolithButtonShape.current,
                                onClick = {
                                    MonolithHaptics.pathChipNav(context, view)
                                    if (signedInEmail != email) {
                                        GoogleDriveAuthManager.setActiveEmail(context, email)
                                        signedInEmail = email
                                        driveStack = listOf("gdrive://root" to accountLabel)
                                    } else if (driveStack.firstOrNull()?.second == "Google Drive") {
                                        driveStack = listOf("gdrive://root" to accountLabel)
                                    }
                                    activeLocation = LocationType.GOOGLE_DRIVE
                                    selectedPaths = emptySet()
                                },
                                elevation = FilterChipDefaults.filterChipElevation(
                                    elevation = if (isDragging) 6.dp else 0.dp,
                                ),
                                label = {
                                    Text(
                                        text = accountLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
                smbServers.forEach { server ->
                    key(server.id) {
                        val serverLabel = server.effectiveDisplayName()
                        val isDragging = draggingSmbId == server.id
                        val dragScale by animateFloatAsState(
                            targetValue = if (isDragging) 1.07f else 1f,
                            label = "smbChipScale",
                        )
                        val canReorder = smbServers.size > 1

                        Box(
                            modifier = Modifier
                                .zIndex(if (isDragging) 1f else 0f)
                                .onGloballyPositioned { coords ->
                                    smbChipBounds[server.id] = coords.positionInParent().x to coords.size.width.toFloat()
                                }
                                .graphicsLayer {
                                    translationX = if (isDragging) smbDragOffsetX else 0f
                                    scaleX = dragScale
                                    scaleY = dragScale
                                    alpha = if (isDragging) 0.92f else 1f
                                }
                                .pointerInput(server.id, canReorder) {
                                    if (!canReorder) return@pointerInput
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            MonolithHaptics.dragLift(view)
                                            draggingSmbId = server.id
                                            smbDragOffsetX = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            smbDragOffsetX += dragAmount.x
                                            val list = currentSmbServers
                                            val idx = list.indexOfFirst { it.id == server.id }
                                            if (idx != -1) {
                                                val (myX, myW) = smbChipBounds[server.id] ?: return@detectDragGesturesAfterLongPress
                                                val draggedCenter = myX + (myW / 2f) + smbDragOffsetX

                                                var swapped = false
                                                if (idx < list.lastIndex) {
                                                    val nextServer = list[idx + 1]
                                                    val (nextX, nextW) = smbChipBounds[nextServer.id] ?: return@detectDragGesturesAfterLongPress
                                                    val nextCenter = nextX + (nextW / 2f)
                                                    if (draggedCenter > nextCenter) {
                                                        val updated = list.toMutableList().apply {
                                                            add(idx + 1, removeAt(idx))
                                                        }
                                                        smbServers = updated
                                                        smbDragOffsetX -= (nextX - myX)
                                                        swapped = true
                                                    }
                                                }
                                                if (!swapped && idx > 0) {
                                                    val prevServer = list[idx - 1]
                                                    val (prevX, prevW) = smbChipBounds[prevServer.id] ?: return@detectDragGesturesAfterLongPress
                                                    val prevCenter = prevX + (prevW / 2f)
                                                    if (draggedCenter < prevCenter) {
                                                        val updated = list.toMutableList().apply {
                                                            add(idx - 1, removeAt(idx))
                                                        }
                                                        smbServers = updated
                                                        smbDragOffsetX += (myX - prevX)
                                                    }
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            draggingSmbId = null
                                            smbDragOffsetX = 0f
                                            SmbConnectionStore.saveServerOrder(context, currentSmbServers.map { it.id })
                                        },
                                        onDragCancel = {
                                            draggingSmbId = null
                                            smbDragOffsetX = 0f
                                        },
                                    )
                                },
                        ) {
                            MonolithFilterChip(
                                selected = activeLocation == LocationType.SMB && activeSmbServerId == server.id,
                                shape = LocalMonolithButtonShape.current,
                                onClick = {
                                    MonolithHaptics.pathChipNav(context, view)
                                    SmbConnectionStore.setActiveServerId(context, server.id)
                                    activeSmbServerId = server.id
                                    smbStack = listOf(server.rootPath() to serverLabel)
                                    smbAuthErrorServerId = null
                                    activeLocation = LocationType.SMB
                                    selectedPaths = emptySet()
                                },
                                elevation = FilterChipDefaults.filterChipElevation(
                                    elevation = if (isDragging) 6.dp else 0.dp,
                                ),
                                label = {
                                    Text(
                                        text = serverLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
                MonolithFilterChip(
                    selected = false,
                    shape = LocalMonolithButtonShape.current,
                    onClick = {
                        showAddStorageDialog = true
                    },
                    label = {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Speicher hinzufügen",
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
                }
            }

            if (searchVisible) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Im Ordner suchen…") },
                    leadingIcon = {
                        Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                if (searchQuery.isNotEmpty()) {
                                    searchQuery = ""
                                } else {
                                    searchVisible = false
                                }
                            },
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Suche schließen", modifier = Modifier.size(18.dp))
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            if (activeLocation == LocationType.LOCAL && !hasStoragePermission) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Speicherzugriff erforderlich",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(onClick = onRequestStoragePermission) {
                        Text("Zugriff erlauben")
                    }
                }
            } else if (activeLocation == LocationType.GOOGLE_DRIVE && signedInEmail == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudQueue,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp),
                    )
                    Text(
                        text = "Mit Google Drive verbinden",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Melde dich mit deinem Google-Konto an, um Dateien direkt zu durchsuchen und Medien zu streamen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        shape = LocalMonolithButtonShape.current,
                        onClick = {
                            signInLauncher.launch(GoogleDriveAuthManager.getSignInIntent(context))
                        },
                    ) {
                        Text("Mit Google anmelden")
                    }
                }
            } else if (activeLocation == LocationType.SMB && smbAuthErrorServerId != null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Dns,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp),
                    )
                    Text(
                        text = "Anmeldung erforderlich",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Für „${activeSmbServer?.effectiveDisplayName() ?: "SMB"}“ werden Zugangsdaten benötigt oder die Anmeldung ist fehlgeschlagen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        shape = LocalMonolithButtonShape.current,
                        onClick = {
                            editingSmbConfig = activeSmbServer
                            showSmbConnectionDialog = true
                        },
                    ) {
                        Text("Zugangsdaten eingeben")
                    }
                }
            } else if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    MonolithLoadingSpinner(
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            } else {
                var isPullRefreshing by remember { mutableStateOf(false) }
                val pullState = rememberPullToRefreshState()
                val pullThresholdReached = pullState.distanceFraction >= 1f
                val targetContentOffsetDp = if (isPullRefreshing) {
                    68f
                } else {
                    pullState.distanceFraction.coerceIn(0f, 1.2f) * 68f
                }
                val contentOffsetDpState = animateFloatAsState(
                    targetValue = targetContentOffsetDp,
                    label = "pullRefreshContentOffset",
                )

                LaunchedEffect(pullThresholdReached) {
                    if (pullThresholdReached && !isPullRefreshing) {
                        MonolithHaptics.refreshDetent(context, view)
                    }
                }

                PullToRefreshBox(
                    isRefreshing = isPullRefreshing,
                    onRefresh = {
                        if (!isPullRefreshing) {
                            isPullRefreshing = true
                            forceRefreshNextLoad = true
                            refreshTrigger++
                            scope.launch {
                                delay(480L)
                                while (isLoading) {
                                    delay(50L)
                                }
                                isPullRefreshing = false
                                MonolithHaptics.refreshComplete(context, view)
                            }
                        }
                    },
                    state = pullState,
                    modifier = Modifier.fillMaxSize(),
                    indicator = {
                        MonolithRefreshIndicator(
                            state = pullState,
                            isRefreshing = isPullRefreshing,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    },
                ) {
                    val listState = rememberLazyListState()
                    val gridState = rememberLazyGridState()
                    var previousSort by remember { mutableStateOf(sortBy to sortOrder) }
                    LaunchedEffect(sortBy, sortOrder, viewMode) {
                        val currentSort = sortBy to sortOrder
                        if (previousSort != currentSort) {
                            previousSort = currentSort
                            listState.scrollToItem(0)
                            gridState.scrollToItem(0)
                        }
                    }
                    val displayedNodes = remember(nodes, searchQuery, searchVisible) {
                        val q = if (searchVisible) searchQuery.trim() else ""
                        if (q.isEmpty()) nodes else nodes.filter { it.name.contains(q, ignoreCase = true) }
                    }
                    fun handleNodeClick(node: VfsNode) {
                        val isSelected = node.path in selectedPaths
                        if (selectedPaths.isNotEmpty()) {
                            selectedPaths = if (isSelected) {
                                selectedPaths - node.path
                            } else {
                                selectedPaths + node.path
                            }
                        } else {
                            when {
                                node.isDirectory -> {
                                    MonolithHaptics.folderOpen(context, view)
                                    when (activeLocation) {
                                        LocationType.GOOGLE_DRIVE -> driveStack = driveStack + (node.path to node.name)
                                        LocationType.SMB -> smbStack = smbStack + (node.path to node.name)
                                        else -> localPath = node.path
                                    }
                                }
                                node.category == FileCategory.VIDEO || node.category == FileCategory.AUDIO -> {
                                    MonolithHaptics.launchItem(context)
                                    val playlist = nodes.filter { it.category == node.category }
                                    onOpenMedia(node, playlist)
                                }
                                node.category == FileCategory.IMAGE -> {
                                    MonolithHaptics.launchItem(context)
                                    val images = nodes.filter { it.category == FileCategory.IMAGE }
                                    onOpenImage(node, images)
                                }
                                node.category == FileCategory.TEXT -> {
                                    MonolithHaptics.launchItem(context)
                                    onOpenText(node)
                                }
                                else -> {
                                    MonolithHaptics.launchItem(context)
                                    onOpenOther(node)
                                }
                            }
                        }
                    }
                    fun handleNodeLongClick(node: VfsNode) {
                        MonolithHaptics.dragLift(view)
                        val isSelected = node.path in selectedPaths
                        selectedPaths = if (isSelected) {
                            selectedPaths - node.path
                        } else {
                            selectedPaths + node.path
                        }
                    }
                    if (viewMode == ViewMode.GRID) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 112.dp),
                            state = gridState,
                            contentPadding = PaddingValues(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationY = contentOffsetDpState.value.dp.toPx()
                                },
                        ) {
                            gridItems(
                                items = displayedNodes,
                                key = { it.id },
                                contentType = { node -> if (node.isDirectory) 0 else 1 },
                            ) { node ->
                                FileGridTile(
                                    node = node,
                                    isSelected = node.path in selectedPaths,
                                    isOfflineCached = node.path in offlineCachedPaths,
                                    onClick = { handleNodeClick(node) },
                                    onLongClick = { handleNodeLongClick(node) },
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationY = contentOffsetDpState.value.dp.toPx()
                                },
                        ) {
                            items(
                                items = displayedNodes,
                                key = { it.id },
                                contentType = { node -> if (node.isDirectory) 0 else 1 },
                            ) { node ->
                                FileRow(
                                    node = node,
                                    isSelected = node.path in selectedPaths,
                                    isOfflineCached = node.path in offlineCachedPaths,
                                    onClick = { handleNodeClick(node) },
                                    onLongClick = { handleNodeLongClick(node) },
                                )
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val currentAnchorIcon = when {
        activeLocation == LocationType.GOOGLE_DRIVE -> Icons.Outlined.CloudQueue
        activeLocation == LocationType.SMB -> Icons.Outlined.Dns
        activeExternalVolume?.kind == ExternalVolumeKind.USB -> Icons.Outlined.Usb
        activeExternalVolume?.kind == ExternalVolumeKind.SD_CARD -> Icons.Outlined.SdStorage
        else -> Icons.Outlined.FolderOpen
    }

    MonolithToolStarMenu(
        expanded = starMenuExpanded,
        anchorCenter = starAnchorCenter,
        anchorIcon = currentAnchorIcon,
        activeDestination = MonolithToolDestination.FILES,
        onSelectFiles = {
            starMenuExpanded = false
        },
        onSelectArchives = {
            onOpenArchiveTool(null, emptyList(), null)
        },
        onSelectStorage = {
            onOpenStorageAnalysis(activeLocalRootPath)
        },
        onSelectDownloader = onOpenDownloader,
        onSelectApps = onSelectApps,
        onSelectSync = onSelectSync,
        onSelectAi = {
            onOpenAiChat(localPath)
        },
        onDismiss = { starMenuExpanded = false },
    )

    val cornerItems = buildList {
        add(
            CornerMenuItem(
                id = "search",
                label = if (searchVisible) "Suche schließen" else "Suchen",
                onClick = {
                    searchVisible = !searchVisible
                    if (!searchVisible) searchQuery = ""
                },
            ),
        )
        val canCreateFolderHere = activeLocation != LocationType.SMB ||
            smbStack.size > 1 ||
            !activeSmbServer?.share.isNullOrBlank()
        if (canCreateFolderHere) {
            add(
                CornerMenuItem(
                    id = "new_folder",
                    label = "Neuer Ordner",
                    onClick = { showCreateFolderDialog = true },
                ),
            )
        }
        add(
            CornerMenuItem(
                id = "view_mode",
                label = if (viewMode == ViewMode.GRID) "Listenansicht" else "Galerieansicht",
                onClick = {
                    val nextMode = if (viewMode == ViewMode.GRID) ViewMode.LIST else ViewMode.GRID
                    AppSettingsStore.update { it.copy(explorerViewMode = nextMode) }
                },
            ),
        )
        add(
            CornerMenuItem(
                id = "sort",
                label = "Sortieren nach",
                subtitle = sortSummaryLabel(sortBy, sortOrder),
                onClick = { showSortDialog = true },
            ),
        )
        add(
            CornerMenuItem(
                id = "hidden",
                label = if (showHidden) "Versteckte ausblenden" else "Versteckte anzeigen",
                onClick = {
                    FolderHiddenPrefsStore.setShowHidden(context, currentPath, !showHidden)
                    hiddenPrefsVersion++
                },
            ),
        )
        if (activeLocation == LocationType.LOCAL && activeExternalVolume != null) {
            add(
                CornerMenuItem(
                    id = "eject_external",
                    label = "Auswerfen",
                    subtitle = "(${activeExternalVolume.name})",
                    onClick = {
                        val opened = runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                },
                            )
                        }.isSuccess
                        if (!opened) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    },
                                )
                            }
                        }
                    },
                ),
            )
        }
        if (activeLocation == LocationType.GOOGLE_DRIVE && signedInEmail != null) {
            add(
                CornerMenuItem(
                    id = "drive_signout",
                    label = "Drive abmelden",
                    subtitle = "(${signedInEmail!!.substringBefore('@')})",
                    onClick = {
                        val targetEmail = signedInEmail
                        scope.launch {
                            GoogleDriveAuthManager.signOut(context, targetEmail)
                            signedInAccounts = GoogleDriveAuthManager.getSignedInAccounts(context)
                            val nextEmail = GoogleDriveAuthManager.getActiveEmail(context)
                            signedInEmail = nextEmail
                            driveStack = listOf(
                                "gdrive://root" to (nextEmail?.substringBefore('@') ?: "Google Drive"),
                            )
                            if (nextEmail == null && activeLocation == LocationType.GOOGLE_DRIVE) {
                                activeLocation = LocationType.LOCAL
                                nodes = emptyList()
                            }
                        }
                    },
                ),
            )
        }
        if (activeLocation == LocationType.SMB && activeSmbServer != null) {
            add(
                CornerMenuItem(
                    id = "smb_edit",
                    label = "SMB bearbeiten",
                    subtitle = "(${activeSmbServer.effectiveDisplayName()})",
                    onClick = {
                        editingSmbConfig = activeSmbServer
                        showSmbConnectionDialog = true
                    },
                ),
            )
            add(
                CornerMenuItem(
                    id = "smb_remove",
                    label = "SMB entfernen",
                    subtitle = "(${activeSmbServer.effectiveDisplayName()})",
                    onClick = {
                        val removingId = activeSmbServer.id
                        SmbConnectionStore.removeServer(context, removingId)
                        smbServers = SmbConnectionStore.getServers(context)
                        val nextServer = SmbConnectionStore.getActiveServer(context)
                        if (nextServer != null) {
                            activeSmbServerId = nextServer.id
                            smbStack = listOf(nextServer.rootPath() to nextServer.effectiveDisplayName())
                            smbAuthErrorServerId = null
                        } else {
                            activeSmbServerId = null
                            smbStack = emptyList()
                            smbAuthErrorServerId = null
                            activeLocation = LocationType.LOCAL
                            nodes = emptyList()
                        }
                    },
                ),
            )
        }
        add(
            CornerMenuItem(
                id = "settings",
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

    val selectionMenuItems = buildList {
        add(
            CornerMenuItem(
                id = "sel_copy",
                label = "Kopieren",
                icon = Icons.Outlined.ContentCopy,
                onClick = {
                    clipboardPaths = selectedPaths.toList()
                    isMoveOperation = false
                    selectedPaths = emptySet()
                },
            ),
        )
        add(
            CornerMenuItem(
                id = "sel_cut",
                label = "Ausschneiden",
                icon = Icons.Outlined.ContentCut,
                onClick = {
                    clipboardPaths = selectedPaths.toList()
                    isMoveOperation = true
                    selectedPaths = emptySet()
                },
            ),
        )
        if (activeLocation == LocationType.GOOGLE_DRIVE || activeLocation == LocationType.SMB) {
            val allSelectedCached = selectedNodes.isNotEmpty() && selectedNodes.all {
                CloudCacheManager.isNodeCached(context, it)
            }
            add(
                CornerMenuItem(
                    id = "sel_cache",
                    label = if (allSelectedCached) "Aus Cache löschen" else "Offline speichern",
                    icon = if (allSelectedCached) Icons.Default.Close else Icons.Outlined.Download,
                    onClick = {
                        val nodesToProcess = selectedNodes
                        if (allSelectedCached) {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    CloudCacheManager.removeCachedNodes(context, nodesToProcess)
                                }
                                cacheVersionTick++
                                selectedPaths = emptySet()
                                snackbarHostState.showSnackbar("Aus dem Zwischenspeicher gelöscht.")
                            }
                        } else {
                            FileTransferService.enqueueCloudDownload(
                                context = context,
                                sources = nodesToProcess.map { it.path },
                            )
                            selectedPaths = emptySet()
                        }
                    },
                ),
            )
        }
        if (selectedPaths.size == 1) {
            val singleNode = selectedNodes.firstOrNull()
            if (singleNode != null) {
                add(
                    CornerMenuItem(
                        id = "sel_rename",
                        label = "Umbenennen",
                        icon = Icons.Outlined.Edit,
                        onClick = { renameTargetNode = singleNode },
                    ),
                )
                if (!singleNode.isDirectory) {
                    add(
                        CornerMenuItem(
                            id = "sel_open_with",
                            label = "Öffnen mit",
                            icon = Icons.AutoMirrored.Outlined.OpenInNew,
                            onClick = {
                                val siblings = when (singleNode.category) {
                                    FileCategory.VIDEO,
                                    FileCategory.AUDIO,
                                    FileCategory.IMAGE,
                                    -> nodes.filter { it.category == singleNode.category }
                                    else -> emptyList()
                                }
                                selectedPaths = emptySet()
                                onOpenWith(singleNode, siblings)
                            },
                        ),
                    )
                    add(
                        CornerMenuItem(
                            id = "sel_share",
                            label = "Teilen",
                            icon = Icons.Outlined.Share,
                            onClick = {
                                selectedPaths = emptySet()
                                if (singleNode.locationType == LocationType.GOOGLE_DRIVE ||
                                    singleNode.locationType == LocationType.SMB
                                ) {
                                    if (CloudCacheManager.isNodeCached(context, singleNode)) {
                                        runCatching {
                                            shareLocalFile(
                                                context = context,
                                                file = CloudCacheManager.cachedFileFor(context, singleNode),
                                                mimeType = singleNode.mimeType,
                                                title = singleNode.name,
                                            )
                                        }.onFailure { err ->
                                            scope.launch {
                                                snackbarHostState.showSnackbar(err.message ?: "Teilen fehlgeschlagen.")
                                            }
                                        }
                                    } else {
                                        shareCloudTarget = singleNode
                                    }
                                } else {
                                    runCatching {
                                        shareLocalFile(
                                            context = context,
                                            file = File(singleNode.path),
                                            mimeType = singleNode.mimeType,
                                            title = singleNode.name,
                                        )
                                    }.onFailure { err ->
                                        scope.launch {
                                            snackbarHostState.showSnackbar(err.message ?: "Teilen fehlgeschlagen.")
                                        }
                                    }
                                }
                            },
                        ),
                    )
                }
            }
        }
        if (activeLocation == LocationType.LOCAL) {
            val singleArchivePath = selectedPaths.singleOrNull()?.takeIf { path ->
                val f = File(path)
                f.isFile && ArchiveEngine.isSupportedArchiveFile(f)
            }
            if (singleArchivePath != null) {
                add(
                    CornerMenuItem(
                        id = "sel_extract",
                        label = "Entpacken",
                        icon = Icons.Outlined.Unarchive,
                        onClick = {
                            selectedPaths = emptySet()
                            onOpenArchiveTool(singleArchivePath, emptyList(), ArchiveToolMode.EXTRACT)
                        },
                    ),
                )
            } else {
                add(
                    CornerMenuItem(
                        id = "sel_pack",
                        label = "Packen",
                        icon = Icons.Outlined.FolderZip,
                        onClick = {
                            val pathsToPack = selectedPaths.toList()
                            selectedPaths = emptySet()
                            onOpenArchiveTool(null, pathsToPack, ArchiveToolMode.PACK)
                        },
                    ),
                )
            }
        }
        add(
            CornerMenuItem(
                id = "sel_delete",
                label = "Löschen",
                icon = Icons.Outlined.Delete,
                isDestructive = true,
                onClick = { showDeleteDialog = true },
            ),
        )
    }

    MonolithCornerMenuOverlay(
        expanded = selectionMenuExpanded,
        anchorCenter = selectionMenuAnchorCenter,
        items = selectionMenuItems,
        onDismiss = { selectionMenuExpanded = false },
    )
    }

    shareCloudTarget?.let { target ->
        MonolithDialog(
            onDismissRequest = {
                if (!isDownloadingForShare) {
                    shareCloudTarget = null
                }
            },
            title = if (target.locationType == LocationType.SMB) "Netzwerkdatei teilen" else "Cloud-Datei teilen",
            dismissLabel = "Abbrechen",
            dismissEnabled = !isDownloadingForShare,
            onDismissClick = { shareCloudTarget = null },
            confirmLabel = "Zwischenspeichern & teilen",
            confirmEnabled = !isDownloadingForShare,
            onConfirmClick = {
                isDownloadingForShare = true
                scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            val outFile = CloudCacheManager.cachedFileFor(context, target)
                            outFile.parentFile?.mkdirs()
                            val alreadyCached = CloudCacheManager.isNodeCached(context, target)
                            if (!alreadyCached) {
                                val remoteProvider = if (target.locationType == LocationType.SMB) {
                                    smbProvider
                                } else {
                                    driveProvider
                                }
                                val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
                                try {
                                    remoteProvider.openInputStream(target.path).use { input ->
                                        tmpFile.outputStream().use { output ->
                                            input.copyTo(output)
                                        }
                                    }
                                    if (outFile.exists()) outFile.delete()
                                    if (!tmpFile.renameTo(outFile)) {
                                        tmpFile.copyTo(outFile, overwrite = true)
                                        tmpFile.delete()
                                    }
                                } finally {
                                    if (tmpFile.exists()) tmpFile.delete()
                                }
                            }
                            outFile
                        }
                    }
                    isDownloadingForShare = false
                    shareCloudTarget = null
                    result.onSuccess { cachedFile ->
                        cacheVersionTick++
                        runCatching {
                            shareLocalFile(
                                context = context,
                                file = cachedFile,
                                mimeType = target.mimeType,
                                title = target.name,
                            )
                        }.onFailure { err ->
                            snackbarHostState.showSnackbar(err.message ?: "Teilen fehlgeschlagen.")
                        }
                    }.onFailure { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Zwischenspeichern fehlgeschlagen.")
                    }
                }
            },
        ) {
            if (isDownloadingForShare) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("„${target.name}“ wird zwischengespeichert…")
                }
            } else {
                val originLabel = if (target.locationType == LocationType.SMB) "im SMB-Netzwerk" else "auf Google Drive"
                Text("„${target.name}“ liegt $originLabel. Zum Teilen kurz zwischenspeichern?")
            }
        }
    }

    if (showAddStorageDialog) {
        AddStorageTypeDialog(
            onSelectGoogleDrive = {
                showAddStorageDialog = false
                scope.launch {
                    signInLauncher.launch(GoogleDriveAuthManager.getAddAccountIntent(context))
                }
            },
            onSelectSmb = {
                showAddStorageDialog = false
                editingSmbConfig = null
                showSmbConnectionDialog = true
            },
            onDismiss = { showAddStorageDialog = false },
        )
    }

    if (showSmbConnectionDialog) {
        SmbConnectionDialog(
            editingConfig = editingSmbConfig,
            existingServers = smbServers,
            onSaveServer = { config ->
                val saved = SmbConnectionStore.addOrUpdateServer(context, config)
                smbServers = SmbConnectionStore.getServers(context)
                activeSmbServerId = saved.id
                smbStack = listOf(saved.rootPath() to saved.effectiveDisplayName())
                smbAuthErrorServerId = null
                activeLocation = LocationType.SMB
                selectedPaths = emptySet()
                showSmbConnectionDialog = false
                editingSmbConfig = null
                smbProvider.invalidateCache(null)
                refreshTrigger++
            },
            onDismiss = {
                showSmbConnectionDialog = false
                editingSmbConfig = null
            },
        )
    }

    if (showSortDialog) {
        MonolithDialog(
            onDismissRequest = { showSortDialog = false },
            title = "Sortieren nach",
            confirmLabel = "Schließen",
            onConfirmClick = { showSortDialog = false },
        ) {
            val options = listOf(
                SortBy.NAME,
                SortBy.DATE_MODIFIED,
                SortBy.DATE_TAKEN,
                SortBy.LAST_OPENED,
                SortBy.SIZE,
                SortBy.TYPE,
            )
            options.forEach { option ->
                val isCurrent = sortBy == option
                val previewOrder = if (isCurrent) sortOrder else defaultSortOrderFor(option)
                MonolithDialogOption(
                    label = sortByLabel(option),
                    subtitle = if (option == SortBy.NAME || option == SortBy.TYPE) null else sortOrderSubtitle(option, previewOrder),
                    subtitleContent = if (option == SortBy.NAME || option == SortBy.TYPE) {
                        {
                            val start = if (previewOrder == SortOrder.ASCENDING) "A" else "Z"
                            val end = if (previewOrder == SortOrder.ASCENDING) "Z" else "A"
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = start,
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
                                    text = end,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        null
                    },
                    selected = isCurrent,
                    onClick = {
                        AppSettingsStore.update { current ->
                            if (current.explorerSortBy == option) {
                                val toggled = if (current.explorerSortOrder == SortOrder.ASCENDING) {
                                    SortOrder.DESCENDING
                                } else {
                                    SortOrder.ASCENDING
                                }
                                current.copy(explorerSortOrder = toggled)
                            } else {
                                current.copy(
                                    explorerSortBy = option,
                                    explorerSortOrder = defaultSortOrderFor(option),
                                )
                            }
                        }
                    },
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            val directionChoices = when (sortBy) {
                SortBy.DATE_MODIFIED, SortBy.DATE_TAKEN, SortBy.SIZE -> listOf(SortOrder.DESCENDING, SortOrder.ASCENDING)
                SortBy.LAST_OPENED, SortBy.NAME, SortBy.TYPE -> listOf(SortOrder.ASCENDING, SortOrder.DESCENDING)
            }
            @Suppress("DEPRECATION")
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                directionChoices.forEach { orderOption ->
                    MonolithFilterChip(
                        selected = sortOrder == orderOption,
                        onClick = {
                            AppSettingsStore.update { it.copy(explorerSortOrder = orderOption) }
                        },
                        shape = LocalMonolithButtonShape.current,
                        label = {
                            if (sortBy == SortBy.NAME || sortBy == SortBy.TYPE) {
                                val start = if (orderOption == SortOrder.ASCENDING) "A" else "Z"
                                val end = if (orderOption == SortOrder.ASCENDING) "Z" else "A"
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(text = start, maxLines = 1, softWrap = false)
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(text = end, maxLines = 1, softWrap = false)
                                }
                            } else {
                                Text(
                                    text = sortOrderChipLabel(sortBy, orderOption),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        MonolithDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = "Neuer Ordner",
            dismissLabel = "Abbrechen",
            onDismissClick = { showCreateFolderDialog = false },
            confirmLabel = "Erstellen",
            confirmEnabled = folderName.isNotBlank(),
            onConfirmClick = {
                val name = folderName
                showCreateFolderDialog = false
                runFileOperation {
                    activeProvider.createDirectory(currentPath, name)
                }
            },
        ) {
            OutlinedTextField(
                value = folderName,
                onValueChange = { folderName = it },
                label = { Text("Ordnername") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    renameTargetNode?.let { target ->
        var newName by remember(target.path) { mutableStateOf(target.name) }
        MonolithDialog(
            onDismissRequest = { renameTargetNode = null },
            title = "Umbenennen",
            dismissLabel = "Abbrechen",
            onDismissClick = { renameTargetNode = null },
            confirmLabel = "Umbenennen",
            confirmEnabled = newName.isNotBlank() && newName.trim() != target.name,
            onConfirmClick = {
                val updatedName = newName
                renameTargetNode = null
                runFileOperation(
                    onSuccess = { selectedPaths = emptySet() },
                ) {
                    activeProvider.rename(target.path, updatedName)
                }
            },
        ) {
            OutlinedTextField(
                value = newName,
                onValueChange = { updated ->
                    newName = updated.replace('\n', ' ').replace('\r', ' ')
                },
                label = { Text("Neuer Name") },
                singleLine = false,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showDeleteDialog) {
        val count = selectedPaths.size
        MonolithDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = "Löschen",
            dismissLabel = "Abbrechen",
            onDismissClick = { showDeleteDialog = false },
            confirmLabel = "Löschen",
            onConfirmClick = {
                val pathsToDelete = selectedPaths.toList()
                showDeleteDialog = false
                runFileOperation(
                    onSuccess = { selectedPaths = emptySet() },
                ) {
                    activeProvider.delete(pathsToDelete)
                }
            },
        ) {
            val message = if (count == 1) {
                val name = selectedNodes.firstOrNull()?.name ?: "Element"
                "„$name“ wirklich löschen?"
            } else {
                "$count Elemente wirklich löschen?"
            }
            Text(message)
        }
    }
}

private fun shareLocalFile(
    context: android.content.Context,
    file: File,
    mimeType: String,
    title: String,
) {
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file,
    )
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType.ifBlank { "*/*" }
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(sendIntent, title))
}

@Composable
private fun ClipboardActionBar(
    count: Int,
    isMoveOperation: Boolean,
    onPaste: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column {
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${if (count == 1) "1 Element" else "$count Elemente"} ${if (isMoveOperation) "ausgeschnitten." else "kopiert."}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onPaste) {
                    Text("Hier einfügen", maxLines = 1, softWrap = false)
                }
                TextButton(onClick = onCancel) {
                    Text("Abbrechen", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerBar(
    mediaUri: String,
    title: String,
    subtitle: String,
    isVideo: Boolean,
    isPlaying: Boolean,
    onOpen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    val mediaPath = remember(mediaUri) {
        ThumbnailEngine.resolveMediaPath(mediaUri)
    }
    val lastModified = remember(mediaPath) {
        if (mediaPath.startsWith("/")) {
            runCatching { File(mediaPath).lastModified() }.getOrDefault(0L)
        } else {
            0L
        }
    }
    val category = if (isVideo) FileCategory.VIDEO else FileCategory.AUDIO
    val thumbnail by produceState<ImageBitmap?>(
        initialValue = ThumbnailEngine.getCachedListThumbnail(
            path = mediaPath,
            lastModifiedMs = lastModified,
        )?.asImageBitmap(),
        key1 = mediaUri,
        key2 = isVideo,
    ) {
        val cached = ThumbnailEngine.getCachedListThumbnail(
            path = mediaPath,
            lastModifiedMs = lastModified,
        )
        if (cached != null) {
            value = cached.asImageBitmap()
            return@produceState
        }
        val listThumb = ThumbnailEngine.loadListThumbnail(
            context = context,
            path = mediaPath,
            category = category,
            lastModifiedMs = lastModified,
        )
        value = (listThumb ?: ThumbnailEngine.loadMediaThumbnail(
            context = context,
            uriString = mediaUri,
            isVideo = isVideo,
        ))?.asImageBitmap()
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpen)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val bitmap = thumbnail
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = if (isVideo) "Video" else "Musik",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(MaterialTheme.shapes.small),
                        )
                    } else {
                        Icon(
                            imageVector = if (isVideo) Icons.Outlined.VideoFile else Icons.Outlined.AudioFile,
                            contentDescription = if (isVideo) "Video" else "Musik",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onTogglePlayPause) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Abspielen",
                    )
                }
                IconButton(onClick = onStop) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Beenden",
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileRow(
    node: VfsNode,
    isSelected: Boolean = false,
    isOfflineCached: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val icon = when (node.category) {
        FileCategory.DIRECTORY -> Icons.Outlined.Folder
        FileCategory.VIDEO -> Icons.Outlined.VideoFile
        FileCategory.AUDIO -> Icons.Outlined.AudioFile
        FileCategory.IMAGE -> Icons.Outlined.Image
        FileCategory.ARCHIVE -> Icons.Outlined.FolderZip
        FileCategory.TEXT, FileCategory.DOCUMENT -> Icons.Outlined.Description
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .monolithSelectedRow(isSelected)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isSelected) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
        } else {
            FileThumbnail(
                node = node,
                fallbackIcon = icon,
                isOfflineCached = isOfflineCached,
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = node.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = if (node.isDirectory) {
                node.childCount?.let { if (it == 1) "1 Element" else "$it Elemente" } ?: "Ordner"
            } else {
                formatBytes(node.sizeBytes)
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (trailingContent != null) {
            trailingContent()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridTile(
    node: VfsNode,
    isSelected: Boolean,
    isOfflineCached: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val context = LocalContext.current
    val supportsPreview = !node.isDirectory && (
        !node.thumbnailUrl.isNullOrBlank() ||
            node.category == FileCategory.IMAGE ||
            node.category == FileCategory.VIDEO ||
            node.category == FileCategory.AUDIO
        )
    val initialBitmap = remember(node.path, node.lastModifiedMs, supportsPreview) {
        if (supportsPreview) {
            ThumbnailEngine.getCachedListThumbnail(
                path = node.path,
                lastModifiedMs = node.lastModifiedMs,
            )?.asImageBitmap()
        } else {
            null
        }
    }
    val thumbnail by produceState<ImageBitmap?>(
        initialValue = initialBitmap,
        key1 = node.path,
        key2 = node.lastModifiedMs,
        key3 = initialBitmap,
    ) {
        if (!supportsPreview || initialBitmap != null) return@produceState
        value = ThumbnailEngine.loadListThumbnail(
            context = context,
            path = node.path,
            category = node.category,
            lastModifiedMs = node.lastModifiedMs,
            thumbnailUrl = node.thumbnailUrl,
        )?.asImageBitmap()
    }
    val fallbackIcon = when (node.category) {
        FileCategory.DIRECTORY -> Icons.Outlined.Folder
        FileCategory.VIDEO -> Icons.Outlined.VideoFile
        FileCategory.AUDIO -> Icons.Outlined.AudioFile
        FileCategory.IMAGE -> Icons.Outlined.Image
        FileCategory.ARCHIVE -> Icons.Outlined.FolderZip
        FileCategory.TEXT, FileCategory.DOCUMENT -> Icons.Outlined.Description
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
    val borderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        isOfflineCached -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
        else -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(
                if (isSelected || isOfflineCached) {
                    Modifier.border(
                        width = if (isSelected) 2.5.dp else 1.5.dp,
                        color = borderColor,
                        shape = MaterialTheme.shapes.small,
                    )
                } else {
                    Modifier
                },
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = thumbnail
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = node.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (node.category == FileCategory.VIDEO) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        .padding(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Video",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = if (node.isDirectory) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(34.dp),
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
            )
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = "Ausgewählt",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .background(MaterialTheme.colorScheme.surface, CircleShape),
            )
        }
    }
}

private data class MiniPlayerSummary(
    val mediaUri: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val isVideo: Boolean = false,
    val isPlaying: Boolean = false,
    val isEnded: Boolean = true,
)

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
