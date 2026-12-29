package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.TaskTag

internal object TagCatalogWindowPlan {
    const val LIMIT = 300
    const val PAGE_SIZE = 50

    fun retain(
        rows: List<TaskTag>,
        viewportId: Int?,
        preceding: Boolean,
    ): List<TaskTag>? {
        if (rows.size <= LIMIT) return rows
        val index = rows.indexOfFirst { it.id == viewportId }
        if (index < 0) return null
        val first = (index - 8).coerceAtLeast(0)
        val last = (index + PAGE_SIZE).coerceAtMost(rows.lastIndex)
        val earliest = (last - LIMIT + 1).coerceAtLeast(0)
        val latest = minOf(first, rows.size - LIMIT)
        val preferred = if (preceding) 0 else rows.size - LIMIT
        val start = preferred.coerceIn(earliest, latest)
        return rows.subList(start, start + LIMIT).toList()
    }
}
