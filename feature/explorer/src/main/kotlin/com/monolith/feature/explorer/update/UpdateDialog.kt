package com.monolith.feature.explorer.update

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monolith.core.common.AppUpdateManager
import com.monolith.core.common.AppUpdateRelease
import com.monolith.core.common.UpdateDownloadProgress
import com.monolith.core.ui.components.MonolithDialog
import com.monolith.core.ui.theme.LocalMonolithButtonShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun UpdateAvailableDialog(
    release: AppUpdateRelease,
    currentVersion: String,
    onDismiss: () -> Unit,
    onSkipVersion: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<UpdateDownloadProgress?>(null) }
    var downloadedFile by remember { mutableStateOf<File?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var needsInstallPermission by remember { mutableStateOf(false) }

    val hasApk = release.apkAsset != null

    fun triggerInstall(apkFile: File) {
        if (!AppUpdateManager.canInstallPackages(context)) {
            needsInstallPermission = true
            AppUpdateManager.openInstallPermissionSettings(context)
            return
        }
        needsInstallPermission = false
        AppUpdateManager.installApk(context, apkFile)
            .onFailure { err ->
                errorMessage = err.message ?: "Die Installation konnte nicht gestartet werden."
            }
    }

    fun startDownload() {
        errorMessage = null
        needsInstallPermission = false
        isDownloading = true
        progress = UpdateDownloadProgress(0L, release.apkAsset?.sizeBytes ?: 0L)
        downloadJob = scope.launch {
            try {
                val result = AppUpdateManager.downloadUpdateApk(
                    context = context,
                    release = release,
                    onProgress = { progress = it },
                )
                isDownloading = false
                result.onSuccess { file ->
                    downloadedFile = file
                    triggerInstall(file)
                }.onFailure { err ->
                    errorMessage = err.message ?: "Der Download ist fehlgeschlagen."
                }
            } catch (_: CancellationException) {
                isDownloading = false
                progress = null
            }
        }
    }

    MonolithDialog(
        onDismissRequest = {
            if (!isDownloading) onDismiss()
        },
        title = "Update verfügbar",
        dismissLabel = if (isDownloading) "Abbrechen" else "Später",
        onDismissClick = {
            if (isDownloading) {
                downloadJob?.cancel()
            } else {
                onDismiss()
            }
        },
        confirmLabel = when {
            isDownloading -> "Lädt…"
            downloadedFile != null -> "Installieren"
            hasApk -> "Herunterladen & installieren"
            else -> "Schließen"
        },
        confirmEnabled = !isDownloading,
        onConfirmClick = {
            when {
                downloadedFile != null -> triggerInstall(downloadedFile!!)
                hasApk -> startDownload()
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
                text = "Installiert ist aktuell Version $currentVersion.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (release.releaseNotes.isNotBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = release.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }

            if (isDownloading) {
                val p = progress
                if (p != null && p.totalBytes > 0L) {
                    val fraction = (p.bytesDownloaded.toFloat() / p.totalBytes.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "${formatUpdateBytes(p.bytesDownloaded)} / ${formatUpdateBytes(p.totalBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "Die neue Version wird heruntergeladen…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (needsInstallPermission) {
                Text(
                    text = "Bitte erlaube Monolith in den Systemeinstellungen das Installieren unbekannter Apps und tippe anschließend erneut auf „Installieren“.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (!hasApk) {
                Text(
                    text = "Für dieses Release wurde keine APK-Datei gefunden.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (!isDownloading && downloadedFile == null) {
                TextButton(
                    shape = LocalMonolithButtonShape.current,
                    onClick = {
                        onSkipVersion(release.versionName)
                        onDismiss()
                    },
                ) {
                    Text("Version überspringen")
                }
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
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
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
