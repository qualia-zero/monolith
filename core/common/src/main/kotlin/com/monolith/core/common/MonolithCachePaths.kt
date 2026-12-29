package com.monolith.core.common

import android.content.Context
import java.io.File

/**
 * Einheitlicher Speicherort für den App-Cache (Thumbnails, Ordnerstrukturen und Aufnahmedaten).
 * Liegt unter `filesDir`, damit Android ihn nicht unerwartet automatisch leert.
 * Downloads und Nutzungsverlauf bleiben bewusst getrennt.
 */
object MonolithCachePaths {
    private const val ROOT_DIR_NAME = "monolith_cache"

    fun rootDir(context: Context): File =
        File(context.applicationContext.filesDir, ROOT_DIR_NAME)

    fun thumbnailsDir(context: Context): File =
        File(rootDir(context), "thumb_cache")

    fun driveStructureDir(context: Context): File =
        File(rootDir(context), "gdrive_dir_cache")

    fun smbStructureDir(context: Context): File =
        File(rootDir(context), "smb_dir_cache")

    fun captureDateFile(context: Context): File =
        File(rootDir(context), "capture_date_cache.json")

    private val LEGACY_CACHE_DIRS = listOf(
        "thumb_cache",
        "gdrive_dir_cache",
        "smb_dir_cache",
        "image_cache",
        "drive_preview",
        "archive_preview",
        "incoming_shared",
    )

    fun totalSizeBytes(context: Context): Long {
        val appCtx = context.applicationContext
        val legacyBytes = LEGACY_CACHE_DIRS.sumOf { name ->
            folderSizeBytes(File(appCtx.cacheDir, name))
        } + folderSizeBytes(File(appCtx.filesDir, "capture_date_cache.json"))
        return folderSizeBytes(rootDir(appCtx)) + legacyBytes
    }

    fun clearAll(context: Context) {
        val appCtx = context.applicationContext
        rootDir(appCtx).deleteRecursively()
        // Alte Cache-Ordner und Vorschaudaten (z. B. Coil image_cache, drive_preview) mit bereinigen.
        LEGACY_CACHE_DIRS.forEach { name ->
            File(appCtx.cacheDir, name).deleteRecursively()
        }
        File(appCtx.filesDir, "capture_date_cache.json").delete()
    }

    private fun folderSizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles().orEmpty().sumOf { folderSizeBytes(it) }
    }
}
