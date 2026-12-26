package com.monolith.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateVersionTest {

    @Test
    fun `isNewerVersion erkennt neuere Versionen korrekt`() {
        assertTrue(AppUpdateManager.isNewerVersion("v1.12.0", "1.11.1"))
        assertTrue(AppUpdateManager.isNewerVersion("2.0.0", "1.99.99"))
        assertTrue(AppUpdateManager.isNewerVersion("1.11.2", "1.11.1"))
        assertTrue(AppUpdateManager.isNewerVersion("1.2", "1.1.9"))
        assertTrue(AppUpdateManager.isNewerVersion("v1.11.1.1", "1.11.1"))
    }

    @Test
    fun `isNewerVersion gibt false bei gleichen oder aelteren Versionen zurueck`() {
        assertFalse(AppUpdateManager.isNewerVersion("v1.11.1", "1.11.1"))
        assertFalse(AppUpdateManager.isNewerVersion("1.11.0", "1.11.1"))
        assertFalse(AppUpdateManager.isNewerVersion("v1.10.9", "1.11.1"))
        assertFalse(AppUpdateManager.isNewerVersion("ungueltig", "1.11.1"))
        assertFalse(AppUpdateManager.isNewerVersion("1.12.0", "abc"))
    }

    @Test
    fun `selectBestApkAsset bevorzugt das korrekte Benennungsformat`() {
        val fallback = UpdateAsset("app-release.apk", "https://example.com/app-release.apk", 10L)
        val exact = UpdateAsset("com.monolith.app_1.12.0.apk", "https://example.com/exact.apk", 20L)
        val checksum = UpdateAsset("checksums.txt", "https://example.com/checksums.txt", 1L)

        val selected = AppUpdateManager.selectBestApkAsset(
            assets = listOf(checksum, fallback, exact),
            packageName = "com.monolith.app",
            versionName = "v1.12.0",
        )
        assertEquals(exact, selected)
    }

    @Test
    fun `selectBestApkAsset gibt null ohne APK zurueck`() {
        val selected = AppUpdateManager.selectBestApkAsset(
            assets = listOf(UpdateAsset("notes.txt", "https://example.com/notes.txt", 1L)),
            packageName = "com.monolith.app",
            versionName = "1.12.0",
        )
        assertNull(selected)
    }
}
