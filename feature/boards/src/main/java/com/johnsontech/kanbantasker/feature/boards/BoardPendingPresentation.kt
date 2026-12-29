package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardColumnSummary

/** Display-only overlays never mutate an authoritative actor or create an editable task snapshot. */
internal object BoardPendingPresentation {
    fun window(
        column: BoardColumnSummary,
        raw: BoardTaskWindowState,
        overlays: Map<Int, BoardPendingMove>,
    ): BoardTaskWindowState {
        if (overlays.isEmpty()) return raw
        val rows = raw.items.filterNot { it.id in overlays }.toMutableList()
        overlays.values.filter { it.targetColumnId == column.column.id }.forEach { pending ->
            val before = pending.request.beforeTaskId?.let { id -> rows.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
            val after = pending.request.afterTaskId?.let { id -> rows.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.plus(1) }
            rows.add((before ?: after ?: rows.size).coerceIn(0, rows.size), pending.originalTask.copy(category = column.column.columnName))
        }
        return raw.copy(items = rows)
    }

    fun header(
        column: BoardColumnSummary,
        overlays: Map<Int, BoardPendingMove>,
    ): BoardColumnSummary {
        val incoming = overlays.values.count { it.targetColumnId == column.column.id }
        val outgoing = overlays.values.count { it.sourceColumnId == column.column.id }
        return column.copy(taskCount = (column.taskCount + incoming - outgoing).coerceAtLeast(0))
    }
}
