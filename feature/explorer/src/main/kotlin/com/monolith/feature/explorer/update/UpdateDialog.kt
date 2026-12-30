package com.monolith.feature.explorer.update

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.monolith.core.common.AppUpdateManager
import com.monolith.core.common.AppUpdateRelease
import com.monolith.core.common.DownloadedUpdateApk
import com.monolith.core.common.InstallBlockReason
import com.monolith.core.ui.components.MonolithDialog
import com.monolith.core.vfs.FileTransferService
import com.monolith.feature.explorer.ai.MarkdownText
import java.util.Locale

@Composable
fun UpdateAvailableDialog(
    release: AppUpdateRelease,
    currentVersion: String,
    initialBlockReason: InstallBlockReason = InstallBlockReason.NONE,
    initialInstallBlocked: Boolean = false,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    var downloadedApk by remember(release.versionName) {
        mutableStateOf(AppUpdateManager.findExistingDownloadedApk(context, release))
    }
    var blockReason by remember(release.versionName, initialBlockReason) {
        mutableStateOf(initialBlockReason)
    }
    var installBlocked by remember(release.versionName, initialInstallBlocked) {
        mutableStateOf(initialInstallBlocked)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && blockReason != InstallBlockReason.NONE) {
                blockReason = AppUpdateManager.getInstallBlockReason(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hasApk = release.apkAsset != null

    fun triggerInstall(apk: DownloadedUpdateApk, openSettingsIfMissing: Boolean = true) {
        val reason = AppUpdateManager.getInstallBlockReason(context)
        if (reason != InstallBlockReason.NONE) {
            blockReason = reason
            installBlocked = false
            if (reason == InstallBlockReason.MISSING_PERMISSION && openSettingsIfMissing) {
                runCatching { AppUpdateManager.openInstallPermissionSettings(context) }
            }
            return
        }
        blockReason = InstallBlockReason.NONE
        installBlocked = false
        AppUpdateManager.installApk(context, apk)
            .onFailure {
                installBlocked = true
            }
    }

    val isHardBlocked = blockReason == InstallBlockReason.ADVANCED_PROTECTION ||
        blockReason == InstallBlockReason.DEVICE_POLICY
    val isCloseOnly = (downloadedApk != null && isHardBlocked) || !hasApk

    MonolithDialog(
        onDismissRequest = onDismiss,
        title = "Update verfügbar",
        dismissLabel = if (isCloseOnly) null else "Schließen",
        onDismissClick = if (isCloseOnly) null else onDismiss,
        confirmLabel = when {
            downloadedApk != null && isHardBlocked -> "Schließen"
            downloadedApk != null && blockReason == InstallBlockReason.MISSING_PERMISSION -> "Einstellungen öffnen"
            downloadedApk != null -> "Installieren"
            hasApk -> "Herunterladen & installieren"
            else -> "Schließen"
        },
        onConfirmClick = {
            when {
                downloadedApk != null && isHardBlocked -> onDismiss()
                downloadedApk != null -> triggerInstall(downloadedApk!!, openSettingsIfMissing = true)
                hasApk -> {
                    FileTransferService.enqueueUpdateDownloadTask(context, release)
                    onDismiss()
                }
                else -> onDismiss()
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Version ${release.versionName}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                val sizeBytes = release.apkAsset?.sizeBytes ?: 0L
                if (sizeBytes > 0L) {
                    Text(
                        text = formatUpdateBytes(sizeBytes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = "Aktuell installiert: $currentVersion.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (release.releaseNotes.isNotBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    MarkdownText(
                        text = release.releaseNotes,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    )
                }
            }

            val apkLocation = if (downloadedApk?.inDownloads == true) "in „Downloads“" else "im App-Cache"
            val apkSource = if (downloadedApk?.inDownloads == true) "aus „Downloads“" else "aus dem App-Cache"
            val showReadyInfo = downloadedApk != null && blockReason == InstallBlockReason.NONE && !installBlocked
            val hasInfoBelowNotes = showReadyInfo || blockReason != InstallBlockReason.NONE || installBlocked || !hasApk

            if (release.releaseNotes.isNotBlank() && hasInfoBelowNotes) {
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (showReadyInfo) {
                Text(
                    text = "Die APK liegt $apkLocation und wird nach der Installation automatisch gelöscht.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (blockReason) {
                InstallBlockReason.ADVANCED_PROTECTION -> {
                    Text(
                        text = "Das erweiterte Sicherheitsprogramm von Android blockiert die APK-Installation auf diesem Gerät. Deaktiviere es in den Gerätesicherheitseinstellungen oder installiere die Datei $apkSource per ADB.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                InstallBlockReason.DEVICE_POLICY -> {
                    Text(
                        text = "Die Installation unbekannter Apps ist durch eine Geräterichtlinie gesperrt. Die APK liegt $apkLocation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                InstallBlockReason.MISSING_PERMISSION -> {
                    Text(
                        text = "Erlaube Monolith in den Einstellungen das Installieren unbekannter Apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                InstallBlockReason.NONE -> Unit
            }

            if (installBlocked) {
                Text(
                    text = "Die Installation wurde vom System blockiert. Die APK liegt $apkLocation und wird nach einer erfolgreichen Installation automatisch gelöscht.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (!hasApk) {
                Text(
                    text = "Dieses Release enthält keine APK-Datei.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/**
 * Dezente, nicht blockierende Leiste am unteren Rand für ein verfügbares App-Update.
 */
@Composable
fun UpdateAvailableBanner(
    release: AppUpdateRelease,
    onOpenDetails: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .zIndex(20f)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenDetails),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Update v${release.versionName} verfügbar.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Schließen",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

private fun formatUpdateBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.GERMAN, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.GERMAN, "%.1f MB", mb)
}
