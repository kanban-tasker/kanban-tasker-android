package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.KanbanTask

/** Contiguous rows around the latest actual viewport, never cursor history. */
internal object CalendarWindowRetention {
    const val LIMIT = 300
    const val PAGE_SIZE = 50

    fun retain(
        rows: List<KanbanTask>,
        visible: Int?,
        preceding: Boolean,
    ): List<KanbanTask>? {
        val index = visible?.let { id -> rows.indexOfFirst { it.id == id } }
        if (index != null && index < 0) return null
        if (rows.size <= LIMIT) return rows
        val first = index ?: if (preceding) 0 else rows.lastIndex
        val last = (first + PAGE_SIZE).coerceAtMost(rows.lastIndex)
        val earliest = (last - LIMIT + 1).coerceAtLeast(0)
        val latest = minOf(first, rows.size - LIMIT)
        val preferred = if (preceding) 0 else rows.size - LIMIT
        val start = preferred.coerceIn(earliest, latest)
        return rows.subList(start, start + LIMIT).toList()
    }
}
