package com.monolith.feature.explorer

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import com.monolith.core.ui.components.MonolithStarMenuOverlay
import com.monolith.core.ui.components.StarMenuItem

enum class MonolithToolDestination {
    FILES,
    ARCHIVES,
    STORAGE,
    DOWNLOADER,
    APPS,
    SYNC,
    AI,
}

/**
 * Shared 7-item Monolith Menu overlay used across all top-level screens
 * (`Dateien`, `Archivmanager`, `Speicherplatz`, `Downloader`, `App-Verwaltung`, `Synchronisation`, `Monolith`).
 */
@Composable
fun MonolithToolStarMenu(
    expanded: Boolean,
    anchorCenter: Offset,
    activeDestination: MonolithToolDestination,
    onSelectFiles: () -> Unit,
    onSelectArchives: () -> Unit,
    onSelectStorage: () -> Unit,
    onSelectDownloader: () -> Unit,
    onSelectAi: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectApps: () -> Unit = {},
    onSelectSync: () -> Unit = {},
    anchorIcon: ImageVector = Icons.Outlined.ViewInAr,
    onAnchorClick: (() -> Unit)? = null,
) {
    val items = remember(
        activeDestination,
        onDismiss,
        onSelectFiles,
        onSelectArchives,
        onSelectStorage,
        onSelectDownloader,
        onSelectApps,
        onSelectSync,
        onSelectAi,
    ) {
        listOf(
            StarMenuItem(
                id = "files",
                label = "Dateien",
                icon = Icons.Outlined.FolderOpen,
                isSelected = activeDestination == MonolithToolDestination.FILES,
                onClick = {
                    if (activeDestination == MonolithToolDestination.FILES) onDismiss() else onSelectFiles()
                },
            ),
            StarMenuItem(
                id = "archives",
                label = "Archivmanager",
                icon = Icons.Outlined.FolderZip,
                isSelected = activeDestination == MonolithToolDestination.ARCHIVES,
                onClick = {
                    if (activeDestination == MonolithToolDestination.ARCHIVES) onDismiss() else onSelectArchives()
                },
            ),
            StarMenuItem(
                id = "storage",
                label = "Speicherplatz",
                icon = Icons.Outlined.PieChart,
                isSelected = activeDestination == MonolithToolDestination.STORAGE,
                onClick = {
                    if (activeDestination == MonolithToolDestination.STORAGE) onDismiss() else onSelectStorage()
                },
            ),
            StarMenuItem(
                id = "downloader",
                label = "Downloader",
                icon = Icons.Outlined.Download,
                isSelected = activeDestination == MonolithToolDestination.DOWNLOADER,
                onClick = {
                    if (activeDestination == MonolithToolDestination.DOWNLOADER) onDismiss() else onSelectDownloader()
                },
            ),
            StarMenuItem(
                id = "apps",
                label = "App-Verwaltung",
                icon = Icons.Outlined.Apps,
                isSelected = activeDestination == MonolithToolDestination.APPS,
                onClick = {
                    if (activeDestination == MonolithToolDestination.APPS) onDismiss() else onSelectApps()
                },
            ),
            StarMenuItem(
                id = "sync",
                label = "Synchronisation",
                icon = Icons.Outlined.Sync,
                isSelected = activeDestination == MonolithToolDestination.SYNC,
                onClick = {
                    if (activeDestination == MonolithToolDestination.SYNC) onDismiss() else onSelectSync()
                },
            ),
            StarMenuItem(
                id = "ai_chat",
                label = "Monolith",
                icon = Icons.Outlined.ViewInAr,
                isSelected = activeDestination == MonolithToolDestination.AI,
                onClick = {
                    if (activeDestination == MonolithToolDestination.AI) onDismiss() else onSelectAi()
                },
            ),
        )
    }

    MonolithStarMenuOverlay(
        expanded = expanded,
        anchorCenter = anchorCenter,
        anchorIcon = anchorIcon,
        onAnchorClick = onAnchorClick,
        items = items,
        onDismiss = onDismiss,
        modifier = modifier,
    )
}
