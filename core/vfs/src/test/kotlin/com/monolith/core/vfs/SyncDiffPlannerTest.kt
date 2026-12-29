package com.monolith.core.vfs

import com.monolith.core.model.SyncActionType
import com.monolith.core.model.SyncConflictStrategy
import com.monolith.core.model.SyncFileEntry
import com.monolith.core.model.SyncRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncDiffPlannerTest {

    private fun baseRule(
        sourcePath: String = "/storage/emulated/0/DCIM",
        targetPath: String = "gdrive://root",
        twoWay: Boolean = false,
        conflictStrategy: SyncConflictStrategy = SyncConflictStrategy.NEWEST_WINS,
        deleteMissing: Boolean = false,
        deleteSourceAfterSync: Boolean = false,
        ignoreHidden: Boolean = true,
    ) = SyncRule(
        id = "r1",
        name = "Test",
        sourcePath = sourcePath,
        targetPath = targetPath,
        twoWay = twoWay,
        conflictStrategy = conflictStrategy,
        deleteMissing = deleteMissing,
        deleteSourceAfterSync = deleteSourceAfterSync,
        ignoreHidden = ignoreHidden,
    )

    @Test
    fun `einweg mit deleteSourceAfterSync markiert neue Dateien zum Verschieben und loescht identische`() {
        val source = mapOf(
            "a.jpg" to SyncFileEntry("a.jpg", 100L, 10_000L),
            "b.jpg" to SyncFileEntry("b.jpg", 200L, 20_000L),
        )
        val target = mapOf(
            "b.jpg" to SyncFileEntry("b.jpg", 200L, 20_500L), // innerhalb 2s Toleranz
            "c.jpg" to SyncFileEntry("c.jpg", 300L, 30_000L),
        )
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(deleteSourceAfterSync = true, deleteMissing = true),
            sourceFiles = source,
            targetFiles = target,
        )
        assertEquals(2, plan.size)
        val a = plan.first { it.relativePath == "a.jpg" }
        assertEquals(SyncActionType.COPY_TO_TARGET_NEW, a.action)
        assertTrue(a.deleteSourceAfterTransfer)

        val b = plan.first { it.relativePath == "b.jpg" }
        assertEquals(SyncActionType.DELETE_SOURCE, b.action)
        assertFalse(plan.any { it.relativePath == "c.jpg" })
    }

    @Test
    fun `einweg von Drive nach Lokal mit deleteSourceAfterSync entfernt Quelldatei nach Transfer`() {
        val source = mapOf(
            "done.jpg" to SyncFileEntry("done.jpg", 500L, 10_000L),
            "new.jpg" to SyncFileEntry("new.jpg", 800L, 20_000L),
        )
        val target = mapOf(
            "done.jpg" to SyncFileEntry("done.jpg", 500L, 10_100L),
        )
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(
                sourcePath = "gdrive://root",
                targetPath = "/storage/emulated/0/Download",
                deleteSourceAfterSync = true,
            ),
            sourceFiles = source,
            targetFiles = target,
        )
        assertEquals(2, plan.size)
        val done = plan.first { it.relativePath == "done.jpg" }
        assertEquals(SyncActionType.DELETE_SOURCE, done.action)
        val newItem = plan.first { it.relativePath == "new.jpg" }
        assertEquals(SyncActionType.COPY_TO_TARGET_NEW, newItem.action)
        assertTrue(newItem.deleteSourceAfterTransfer)
    }

    @Test
    fun `einweg erkennt eindeutige Verschiebung im Ziel statt Kopie und Loeschen`() {
        val source = mapOf(
            "Urlaub/foto.jpg" to SyncFileEntry("Urlaub/foto.jpg", 1_500L, 50_000L),
        )
        val target = mapOf(
            "foto.jpg" to SyncFileEntry("foto.jpg", 1_500L, 50_400L),
        )
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(deleteMissing = true),
            sourceFiles = source,
            targetFiles = target,
        )
        assertEquals(1, plan.size)
        val move = plan.first()
        assertEquals(SyncActionType.MOVE_IN_TARGET, move.action)
        assertEquals("foto.jpg", move.fromRelativePath)
        assertEquals("Urlaub/foto.jpg", move.relativePath)
    }

    @Test
    fun `zwei wege erkennt Verschiebungen auf beiden Seiten`() {
        val snapshot = mapOf(
            "alt/a.txt" to SyncFileEntry("alt/a.txt", 120L, 10_000L),
            "alt/b.txt" to SyncFileEntry("alt/b.txt", 240L, 20_000L),
        )
        val source = mapOf(
            "neu/a.txt" to SyncFileEntry("neu/a.txt", 120L, 10_000L),
            "alt/b.txt" to SyncFileEntry("alt/b.txt", 240L, 20_000L),
        )
        val target = mapOf(
            "alt/a.txt" to SyncFileEntry("alt/a.txt", 120L, 10_000L),
            "neu/b.txt" to SyncFileEntry("neu/b.txt", 240L, 20_000L),
        )
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(twoWay = true, deleteMissing = true),
            sourceFiles = source,
            targetFiles = target,
            lastSnapshot = snapshot,
        )
        assertEquals(2, plan.size)
        val moveTarget = plan.first { it.action == SyncActionType.MOVE_IN_TARGET }
        assertEquals("alt/a.txt", moveTarget.fromRelativePath)
        assertEquals("neu/a.txt", moveTarget.relativePath)

        val moveSource = plan.first { it.action == SyncActionType.MOVE_IN_SOURCE }
        assertEquals("alt/b.txt", moveSource.fromRelativePath)
        assertEquals("neu/b.txt", moveSource.relativePath)
    }

    @Test
    fun `zwei wege nutzt snapshot um loeschungen von neuen dateien zu unterscheiden`() {
        val prev = mapOf(
            "deleted_target.txt" to SyncFileEntry("deleted_target.txt", 10L, 1_000L),
        )
        val source = mapOf(
            "deleted_target.txt" to SyncFileEntry("deleted_target.txt", 10L, 1_000L),
            "brand_new.txt" to SyncFileEntry("brand_new.txt", 20L, 5_000L),
        )
        val target = emptyMap<String, SyncFileEntry>()
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(twoWay = true, deleteMissing = true),
            sourceFiles = source,
            targetFiles = target,
            lastSnapshot = prev,
        )
        assertEquals(SyncActionType.COPY_TO_TARGET_NEW, plan.first { it.relativePath == "brand_new.txt" }.action)
        assertEquals(SyncActionType.DELETE_SOURCE, plan.first { it.relativePath == "deleted_target.txt" }.action)
    }

    @Test
    fun `versteckte dateien werden standardmaessig ignoriert`() {
        val source = mapOf(
            ".nomedia" to SyncFileEntry(".nomedia", 0L, 1_000L),
            "sub/.hidden/a.jpg" to SyncFileEntry("sub/.hidden/a.jpg", 100L, 1_000L),
            "sichtbar.jpg" to SyncFileEntry("sichtbar.jpg", 100L, 1_000L),
        )
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(ignoreHidden = true),
            sourceFiles = source,
            targetFiles = emptyMap(),
        )
        assertEquals(1, plan.size)
        assertEquals("sichtbar.jpg", plan.first().relativePath)
    }

    @Test
    fun `konfliktstrategie SKIP ueberspringt abweichende dateien`() {
        val source = mapOf("doc.txt" to SyncFileEntry("doc.txt", 100L, 20_000L))
        val target = mapOf("doc.txt" to SyncFileEntry("doc.txt", 120L, 10_000L))
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(conflictStrategy = SyncConflictStrategy.SKIP),
            sourceFiles = source,
            targetFiles = target,
        )
        assertEquals(1, plan.size)
        assertEquals(SyncActionType.CONFLICT_SKIP, plan.first().action)
    }

    @Test
    fun `deleteSourceAfterSync loescht quelle nicht bei fehlendem zeitstempel`() {
        val source = mapOf("a.bin" to SyncFileEntry("a.bin", 100L, 0L))
        val target = mapOf("a.bin" to SyncFileEntry("a.bin", 100L, 10_000L))
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(deleteSourceAfterSync = true),
            sourceFiles = source,
            targetFiles = target,
        )
        assertEquals(1, plan.size)
        assertEquals(SyncActionType.CONFLICT_SKIP, plan.first().action)
    }

    @Test
    fun `hashvergleich erkennt identischen inhalt trotz unterschiedlichem zeitstempel`() {
        val source = mapOf("a.bin" to SyncFileEntry("a.bin", 100L, 1_000L, md5 = "abc123"))
        val target = mapOf("a.bin" to SyncFileEntry("a.bin", 100L, 999_000L, md5 = "abc123"))
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(deleteSourceAfterSync = true),
            sourceFiles = source,
            targetFiles = target,
        )
        assertEquals(1, plan.size)
        assertEquals(SyncActionType.DELETE_SOURCE, plan.first().action)
    }

    @Test
    fun `hashvergleich erkennt abweichenden inhalt trotz gleicher groesse und zeitstempel`() {
        val source = mapOf("a.bin" to SyncFileEntry("a.bin", 100L, 10_000L, md5 = "aaa111"))
        val target = mapOf("a.bin" to SyncFileEntry("a.bin", 100L, 10_000L, md5 = "bbb222"))
        val plan = SyncDiffPlanner.plan(
            rule = baseRule(conflictStrategy = SyncConflictStrategy.SOURCE_WINS),
            sourceFiles = source,
            targetFiles = target,
        )
        assertEquals(1, plan.size)
        assertEquals(SyncActionType.COPY_TO_TARGET_UPDATE, plan.first().action)
    }
}
