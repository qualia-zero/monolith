package com.monolith.core.vfs

import com.monolith.core.model.LocationType
import com.monolith.core.model.SyncActionType
import com.monolith.core.model.SyncConflictStrategy
import com.monolith.core.model.SyncDirection
import com.monolith.core.model.SyncFileEntry
import com.monolith.core.model.SyncRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncDiffPlannerTest {

    private fun baseRule(
        direction: SyncDirection = SyncDirection.UPLOAD_ONLY,
        conflictStrategy: SyncConflictStrategy = SyncConflictStrategy.NEWEST_WINS,
        deleteMissing: Boolean = false,
        deleteSourceAfterSync: Boolean = false,
        ignoreHidden: Boolean = true,
    ) = SyncRule(
        id = "r1",
        name = "Test",
        localPath = "/storage/emulated/0/DCIM",
        remotePath = "gdrive://root",
        remoteLocationType = LocationType.GOOGLE_DRIVE,
        direction = direction,
        conflictStrategy = conflictStrategy,
        deleteMissing = deleteMissing,
        deleteSourceAfterSync = deleteSourceAfterSync,
        ignoreHidden = ignoreHidden,
    )

    @Test
    fun `upload only mit deleteSourceAfterSync markiert neue Dateien zum Verschieben und loescht identische`() {
        val local = mapOf(
            "a.jpg" to SyncFileEntry("a.jpg", 100L, 10_000L),
            "b.jpg" to SyncFileEntry("b.jpg", 200L, 20_000L),
        )
        val remote = mapOf(
            "b.jpg" to SyncFileEntry("b.jpg", 200L, 20_500L), // innerhalb 2s Toleranz
            "c.jpg" to SyncFileEntry("c.jpg", 300L, 30_000L),
        )
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(direction = SyncDirection.UPLOAD_ONLY, deleteSourceAfterSync = true, deleteMissing = true),
            localFiles = local,
            remoteFiles = remote,
        )
        assertEquals(2, plan.size)
        val a = plan.first { it.relativePath == "a.jpg" }
        assertEquals(SyncActionType.UPLOAD_NEW, a.action)
        assertTrue(a.deleteSourceAfterTransfer)

        val b = plan.first { it.relativePath == "b.jpg" }
        assertEquals(SyncActionType.DELETE_LOCAL, b.action)
        assertFalse(plan.any { it.relativePath == "c.jpg" })
    }

    @Test
    fun `download only mit deleteSourceAfterSync entfernt entfernte Dateien nach Transfer`() {
        val local = mapOf(
            "done.jpg" to SyncFileEntry("done.jpg", 500L, 10_000L),
        )
        val remote = mapOf(
            "done.jpg" to SyncFileEntry("done.jpg", 500L, 10_100L),
            "new.jpg" to SyncFileEntry("new.jpg", 800L, 20_000L),
        )
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(direction = SyncDirection.DOWNLOAD_ONLY, deleteSourceAfterSync = true),
            localFiles = local,
            remoteFiles = remote,
        )
        assertEquals(2, plan.size)
        val done = plan.first { it.relativePath == "done.jpg" }
        assertEquals(SyncActionType.DELETE_REMOTE, done.action)
        val newItem = plan.first { it.relativePath == "new.jpg" }
        assertEquals(SyncActionType.DOWNLOAD_NEW, newItem.action)
        assertTrue(newItem.deleteSourceAfterTransfer)
    }

    @Test
    fun `two way nutzt snapshot um loeschungen von neuen dateien zu unterscheiden`() {
        val prev = mapOf(
            "deleted_remote.txt" to SyncFileEntry("deleted_remote.txt", 10L, 1_000L),
        )
        val local = mapOf(
            "deleted_remote.txt" to SyncFileEntry("deleted_remote.txt", 10L, 1_000L),
            "brand_new.txt" to SyncFileEntry("brand_new.txt", 20L, 5_000L),
        )
        val remote = emptyMap<String, SyncFileEntry>()
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(direction = SyncDirection.TWO_WAY, deleteMissing = true),
            localFiles = local,
            remoteFiles = remote,
            lastSnapshot = prev,
        )
        assertEquals(SyncActionType.UPLOAD_NEW, plan.first { it.relativePath == "brand_new.txt" }.action)
        assertEquals(SyncActionType.DELETE_LOCAL, plan.first { it.relativePath == "deleted_remote.txt" }.action)
    }

    @Test
    fun `versteckte dateien werden standardmaessig ignoriert`() {
        val local = mapOf(
            ".nomedia" to SyncFileEntry(".nomedia", 0L, 1_000L),
            "sub/.hidden/a.jpg" to SyncFileEntry("sub/.hidden/a.jpg", 100L, 1_000L),
            "sichtbar.jpg" to SyncFileEntry("sichtbar.jpg", 100L, 1_000L),
        )
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(ignoreHidden = true),
            localFiles = local,
            remoteFiles = emptyMap(),
        )
        assertEquals(1, plan.size)
        assertEquals("sichtbar.jpg", plan.first().relativePath)
    }

    @Test
    fun `konfliktstrategie SKIP ueberspringt abweichende dateien`() {
        val local = mapOf("doc.txt" to SyncFileEntry("doc.txt", 100L, 20_000L))
        val remote = mapOf("doc.txt" to SyncFileEntry("doc.txt", 120L, 10_000L))
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(direction = SyncDirection.UPLOAD_ONLY, conflictStrategy = SyncConflictStrategy.SKIP),
            localFiles = local,
            remoteFiles = remote,
        )
        assertEquals(1, plan.size)
        assertEquals(SyncActionType.CONFLICT_SKIP, plan.first().action)
    }

    @Test
    fun `deleteSourceAfterSync loescht quelle nicht bei fehlendem zeitstempel`() {
        val local = mapOf("a.bin" to SyncFileEntry("a.bin", 100L, 0L))
        val remote = mapOf("a.bin" to SyncFileEntry("a.bin", 100L, 10_000L))
        val uploadPlan = SyncDiffPlanner.plan(
            rule = baseRule(direction = SyncDirection.UPLOAD_ONLY, deleteSourceAfterSync = true),
            localFiles = local,
            remoteFiles = remote,
        )
        assertEquals(1, uploadPlan.size)
        assertEquals(SyncActionType.CONFLICT_SKIP, uploadPlan.first().action)

        val downloadPlan = SyncDiffPlanner.plan(
            rule = baseRule(direction = SyncDirection.DOWNLOAD_ONLY, deleteSourceAfterSync = true),
            localFiles = local,
            remoteFiles = remote,
        )
        assertEquals(1, downloadPlan.size)
        assertEquals(SyncActionType.CONFLICT_SKIP, downloadPlan.first().action)
    }
}
