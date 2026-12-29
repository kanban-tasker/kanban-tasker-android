package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.KanbanColumn

internal object TaskEditorColumnWindowPlan {
    const val LIMIT = 300

    fun retain(
        rows: List<KanbanColumn>,
        viewportId: Int?,
        preceding: Boolean,
    ): List<KanbanColumn>? {
        if (rows.size <= LIMIT) return rows
        val index = rows.indexOfFirst { it.id == viewportId }
        if (index < 0) return null
        val earliest = (index + 50 - LIMIT + 1).coerceAtLeast(0)
        val latest = minOf((index - 8).coerceAtLeast(0), rows.size - LIMIT)
        if (earliest > latest) return null
        val start = (if (preceding) 0 else rows.size - LIMIT).coerceIn(earliest, latest)
        return rows.subList(start, start + LIMIT).toList()
    }
}
