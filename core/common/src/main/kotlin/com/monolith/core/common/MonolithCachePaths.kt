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

    fun totalSizeBytes(context: Context): Long =
        folderSizeBytes(rootDir(context))

    fun clearAll(context: Context) {
        val appCtx = context.applicationContext
        rootDir(appCtx).deleteRecursively()
        // Alte Cache-Orte einmalig mit bereinigen.
        File(appCtx.cacheDir, "thumb_cache").deleteRecursively()
        File(appCtx.cacheDir, "gdrive_dir_cache").deleteRecursively()
        File(appCtx.cacheDir, "smb_dir_cache").deleteRecursively()
        File(appCtx.filesDir, "capture_date_cache.json").delete()
    }

    private fun folderSizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles().orEmpty().sumOf { folderSizeBytes(it) }
    }
}
