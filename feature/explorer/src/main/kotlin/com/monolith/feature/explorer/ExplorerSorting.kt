package com.monolith.feature.explorer

import com.monolith.core.model.SortBy
import com.monolith.core.model.SortOrder
import com.monolith.core.model.VfsNode

internal fun defaultSortOrderFor(sortBy: SortBy): SortOrder = when (sortBy) {
    SortBy.DATE_MODIFIED -> SortOrder.DESCENDING
    SortBy.DATE_TAKEN -> SortOrder.DESCENDING
    SortBy.SIZE -> SortOrder.DESCENDING
    SortBy.LAST_OPENED -> SortOrder.ASCENDING
    SortBy.NAME -> SortOrder.ASCENDING
    SortBy.TYPE -> SortOrder.ASCENDING
}

internal fun sortVfsNodes(
    nodes: List<VfsNode>,
    sortBy: SortBy,
    sortOrder: SortOrder,
    dateTakenLookup: (VfsNode) -> Long = { it.dateTakenMs },
    lastOpenedLookup: (String) -> Long = { 0L },
): List<VfsNode> {
    val itemComparator: Comparator<VfsNode> = when (sortBy) {
        SortBy.NAME -> {
            val base = compareBy<VfsNode> { it.name.lowercase() }
            if (sortOrder == SortOrder.DESCENDING) base.reversed() else base
        }
        SortBy.SIZE -> {
            val base = compareBy<VfsNode> { it.sizeBytes }
            (if (sortOrder == SortOrder.DESCENDING) base.reversed() else base)
                .thenBy { it.name.lowercase() }
        }
        SortBy.DATE_MODIFIED -> {
            val base = compareBy<VfsNode> { it.lastModifiedMs }
            (if (sortOrder == SortOrder.DESCENDING) base.reversed() else base)
                .thenBy { it.name.lowercase() }
        }
        SortBy.DATE_TAKEN -> {
            Comparator<VfsNode> { a, b ->
                val ta = dateTakenLookup(a)
                val tb = dateTakenLookup(b)
                val aHas = ta > 0L
                val bHas = tb > 0L
                when {
                    aHas && !bHas -> -1
                    !aHas && bHas -> 1
                    !aHas && !bHas -> a.name.lowercase().compareTo(b.name.lowercase())
                    else -> {
                        val cmp = if (sortOrder == SortOrder.DESCENDING) tb.compareTo(ta) else ta.compareTo(tb)
                        if (cmp != 0) cmp else a.name.lowercase().compareTo(b.name.lowercase())
                    }
                }
            }
        }
        SortBy.TYPE -> {
            val base = compareBy<VfsNode> { it.category.name }
            (if (sortOrder == SortOrder.DESCENDING) base.reversed() else base)
                .thenBy { it.name.lowercase() }
        }
        SortBy.LAST_OPENED -> {
            val base = compareBy<VfsNode> { lastOpenedLookup(it.path) }
            (if (sortOrder == SortOrder.DESCENDING) base.reversed() else base)
                .thenBy { it.name.lowercase() }
        }
    }
    return nodes.sortedWith(
        compareByDescending<VfsNode> { it.isDirectory }.then(itemComparator),
    )
}

internal fun sortByLabel(sortBy: SortBy): String = when (sortBy) {
    SortBy.NAME -> "Name"
    SortBy.DATE_MODIFIED -> "Änderungsdatum"
    SortBy.DATE_TAKEN -> "Aufnahmedatum"
    SortBy.SIZE -> "Größe"
    SortBy.TYPE -> "Typ"
    SortBy.LAST_OPENED -> "Nutzung"
}

internal fun sortOrderChipLabel(sortBy: SortBy, sortOrder: SortOrder): String = when (sortBy) {
    SortBy.DATE_MODIFIED, SortBy.DATE_TAKEN -> if (sortOrder == SortOrder.DESCENDING) "Neueste zuerst" else "Älteste zuerst"
    SortBy.SIZE -> if (sortOrder == SortOrder.DESCENDING) "Größte zuerst" else "Kleinste zuerst"
    SortBy.LAST_OPENED -> if (sortOrder == SortOrder.DESCENDING) "Zuletzt geöffnet" else "Vernachlässigt"
    SortBy.NAME, SortBy.TYPE -> if (sortOrder == SortOrder.ASCENDING) "A → Z" else "Z → A"
}

internal fun sortOrderSubtitle(sortBy: SortBy, sortOrder: SortOrder): String =
    sortOrderChipLabel(sortBy, sortOrder)

internal fun sortSummaryLabel(sortBy: SortBy, sortOrder: SortOrder): String {
    val shortOrder = when (sortBy) {
        SortBy.DATE_MODIFIED, SortBy.DATE_TAKEN -> if (sortOrder == SortOrder.DESCENDING) "Neueste" else "Älteste"
        SortBy.SIZE -> if (sortOrder == SortOrder.DESCENDING) "Größte" else "Kleinste"
        SortBy.LAST_OPENED -> if (sortOrder == SortOrder.DESCENDING) "Zuletzt" else "Vernachlässigt"
        SortBy.NAME, SortBy.TYPE -> if (sortOrder == SortOrder.ASCENDING) "A–Z" else "Z–A"
    }
    return "(${sortByLabel(sortBy)} · $shortOrder)"
}
