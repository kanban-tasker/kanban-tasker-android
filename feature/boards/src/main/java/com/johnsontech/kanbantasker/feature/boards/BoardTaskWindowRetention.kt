package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardTaskSummary

/** A contiguous reversible window must retain the viewport, editor and pending-move identities. */
internal object BoardTaskWindowRetention {
    const val LIMIT = 300
    const val PAGE_SIZE = 50

    fun retain(
        rows: List<BoardTaskSummary>,
        viewport: BoardTaskViewport?,
        pins: Set<Int>,
        preceding: Boolean,
    ): List<BoardTaskSummary>? {
        if (rows.size <= LIMIT) return rows
        val visible = rows.indexOfFirst { it.id == viewport?.taskId }
        val protected = rows.indices.filter { rows[it].id in pins }.toMutableList()
        if (visible >= 0) {
            protected.add((visible - 8).coerceAtLeast(0))
            protected.add((visible + PAGE_SIZE).coerceAtMost(rows.lastIndex))
        } else {
            protected.add(0)
        }
        val first = protected.min()
        val last = protected.max()
        if (last - first >= LIMIT) return null
        val earliest = (last - LIMIT + 1).coerceAtLeast(0)
        val latest = minOf(first, rows.size - LIMIT)
        val preferred = if (preceding) 0 else rows.size - LIMIT
        val start = preferred.coerceIn(earliest, latest)
        return rows.subList(start, (start + LIMIT).coerceAtMost(rows.size)).toList()
    }
}
