package com.monolith.feature.explorer

import com.monolith.core.model.FileCategory
import com.monolith.core.model.LocationType
import com.monolith.core.model.SortBy
import com.monolith.core.model.SortOrder
import com.monolith.core.model.VfsNode
import org.junit.Assert.assertEquals
import org.junit.Test

class ExplorerSortingTest {

    private fun node(
        name: String,
        isDirectory: Boolean = false,
        sizeBytes: Long = 0L,
        lastModifiedMs: Long = 0L,
        category: FileCategory = if (isDirectory) FileCategory.DIRECTORY else FileCategory.OTHER,
    ) = VfsNode(
        id = "/$name",
        name = name,
        path = "/$name",
        parentPath = "/",
        locationType = LocationType.LOCAL,
        isDirectory = isDirectory,
        sizeBytes = sizeBytes,
        lastModifiedMs = lastModifiedMs,
        mimeType = "*/*",
        category = category,
    )

    @Test
    fun `defaultSortOrderFor uses newest first for date and largest first for size`() {
        assertEquals(SortOrder.DESCENDING, defaultSortOrderFor(SortBy.DATE_MODIFIED))
        assertEquals(SortOrder.DESCENDING, defaultSortOrderFor(SortBy.SIZE))
        assertEquals(SortOrder.ASCENDING, defaultSortOrderFor(SortBy.NAME))
        assertEquals(SortOrder.ASCENDING, defaultSortOrderFor(SortBy.TYPE))
    }

    @Test
    fun `sortVfsNodes keeps directories first and sorts newest first when descending`() {
        val items = listOf(
            node("old.txt", lastModifiedMs = 1_000L),
            node("FolderB", isDirectory = true, lastModifiedMs = 500L),
            node("newest.txt", lastModifiedMs = 5_000L),
            node("FolderA", isDirectory = true, lastModifiedMs = 3_000L),
            node("middle.txt", lastModifiedMs = 2_000L),
        )

        val newestFirst = sortVfsNodes(items, SortBy.DATE_MODIFIED, SortOrder.DESCENDING)
        assertEquals(
            listOf("FolderA", "FolderB", "newest.txt", "middle.txt", "old.txt"),
            newestFirst.map { it.name },
        )

        val oldestFirst = sortVfsNodes(items, SortBy.DATE_MODIFIED, SortOrder.ASCENDING)
        assertEquals(
            listOf("FolderB", "FolderA", "old.txt", "middle.txt", "newest.txt"),
            oldestFirst.map { it.name },
        )
    }

    @Test
    fun `sortVfsNodes sorts size numerically and uses name tie-breaker`() {
        val items = listOf(
            node("small.bin", sizeBytes = 90L),
            node("large.bin", sizeBytes = 10_000L),
            node("b_same.bin", sizeBytes = 500L),
            node("a_same.bin", sizeBytes = 500L),
        )

        val largestFirst = sortVfsNodes(items, SortBy.SIZE, SortOrder.DESCENDING)
        assertEquals(
            listOf("large.bin", "a_same.bin", "b_same.bin", "small.bin"),
            largestFirst.map { it.name },
        )

        val smallestFirst = sortVfsNodes(items, SortBy.SIZE, SortOrder.ASCENDING)
        assertEquals(
            listOf("small.bin", "a_same.bin", "b_same.bin", "large.bin"),
            smallestFirst.map { it.name },
        )
    }

    @Test
    fun `sortVfsNodes sorts name ascending and descending`() {
        val items = listOf(
            node("charlie.txt"),
            node("Alpha.txt"),
            node("bravo.txt"),
        )

        assertEquals(
            listOf("Alpha.txt", "bravo.txt", "charlie.txt"),
            sortVfsNodes(items, SortBy.NAME, SortOrder.ASCENDING).map { it.name },
        )
        assertEquals(
            listOf("charlie.txt", "bravo.txt", "Alpha.txt"),
            sortVfsNodes(items, SortBy.NAME, SortOrder.DESCENDING).map { it.name },
        )
    }

    @Test
    fun `sortVfsNodes sorts last opened descending and ascending`() {
        val items = listOf(
            node("never.mkv"),
            node("old.mkv"),
            node("recent.mkv"),
        )
        val openedAt = mapOf(
            "/old.mkv" to 1_000L,
            "/recent.mkv" to 5_000L,
        )

        assertEquals(
            listOf("recent.mkv", "old.mkv", "never.mkv"),
            sortVfsNodes(items, SortBy.LAST_OPENED, SortOrder.DESCENDING, lastOpenedLookup = { openedAt[it] ?: 0L }).map { it.name },
        )
        assertEquals(
            listOf("never.mkv", "old.mkv", "recent.mkv"),
            sortVfsNodes(items, SortBy.LAST_OPENED, SortOrder.ASCENDING, lastOpenedLookup = { openedAt[it] ?: 0L }).map { it.name },
        )
    }

    @Test
    fun `sortVfsNodes sorts date taken and always puts files without capture date at bottom`() {
        val items = listOf(
            node("Folder", isDirectory = true),
            node("b_no_date.png"),
            node("old.jpg"),
            node("a_no_date.png"),
            node("new.jpg"),
        )
        val takenAt = mapOf(
            "/old.jpg" to 1_000L,
            "/new.jpg" to 9_000L,
        )

        assertEquals(
            listOf("Folder", "new.jpg", "old.jpg", "a_no_date.png", "b_no_date.png"),
            sortVfsNodes(items, SortBy.DATE_TAKEN, SortOrder.DESCENDING, dateTakenLookup = { takenAt[it.path] ?: 0L }).map { it.name },
        )
        assertEquals(
            listOf("Folder", "old.jpg", "new.jpg", "a_no_date.png", "b_no_date.png"),
            sortVfsNodes(items, SortBy.DATE_TAKEN, SortOrder.ASCENDING, dateTakenLookup = { takenAt[it.path] ?: 0L }).map { it.name },
        )
    }
}
