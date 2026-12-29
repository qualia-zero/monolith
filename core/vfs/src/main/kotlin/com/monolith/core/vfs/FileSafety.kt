package com.monolith.core.vfs

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Ersetzt [destFile] sicher durch [tempFile], ohne die alte Datei bei Fehlern zu verlieren.
 */
internal fun replaceFileAtomically(
    tempFile: File,
    destFile: File,
    overwrite: Boolean,
) {
    if (!overwrite) {
        if (destFile.exists()) {
            throw IOException("Ziel existiert bereits: ${destFile.absolutePath}")
        }
        if (!tempFile.renameTo(destFile)) {
            throw IOException("Temporäre Datei konnte nicht verschoben werden: ${destFile.absolutePath}")
        }
        return
    }

    // Bevorzugt ein atomares Umbenennen auf Dateisystemebene.
    val movedAtomically = runCatching {
        Files.move(
            tempFile.toPath(),
            destFile.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE,
        )
    }.isSuccess
    if (movedAtomically) return

    val movedReplacing = try {
        Files.move(
            tempFile.toPath(),
            destFile.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
        )
        true
    } catch (_: AtomicMoveNotSupportedException) {
        false
    } catch (_: IOException) {
        false
    }
    if (movedReplacing) return

    if (!destFile.exists()) {
        if (!tempFile.renameTo(destFile)) {
            throw IOException("Temporäre Datei konnte nicht verschoben werden: ${destFile.absolutePath}")
        }
        return
    }

    // Sicherungs-Fallback: Alte Datei erst beiseite schieben und bei Fehlschlag zurückholen.
    val backupFile = File(destFile.parentFile ?: File("."), ".monolith_bak_${UUID.randomUUID()}")
    if (!destFile.renameTo(backupFile)) {
        throw IOException("Bestehende Zieldatei konnte nicht ersetzt werden: ${destFile.absolutePath}")
    }
    if (tempFile.renameTo(destFile)) {
        runCatching { backupFile.delete() }
    } else {
        val restored = backupFile.renameTo(destFile)
        if (!restored) {
            throw IOException(
                "Zieldatei konnte nicht ersetzt und nicht wiederhergestellt werden. Sicherung liegt unter: ${backupFile.absolutePath}",
            )
        }
        throw IOException("Temporäre Datei konnte nicht verschoben werden: ${destFile.absolutePath}")
    }
}

/**
 * Prüft vor lokalen Schreibvorgängen, ob genügend freier Speicherplatz vorhanden ist.
 */
internal fun ensureLocalFreeSpace(targetDir: File, requiredBytes: Long) {
    if (requiredBytes <= 0L) return
    val probeDir = generateSequence(targetDir) { it.parentFile }
        .firstOrNull { it.exists() }
        ?: return
    val usableBytes = runCatching { probeDir.usableSpace }.getOrDefault(0L)
    if (usableBytes in 1 until requiredBytes) {
        throw IOException("Nicht genügend freier Speicherplatz im Zielordner.")
    }
}
