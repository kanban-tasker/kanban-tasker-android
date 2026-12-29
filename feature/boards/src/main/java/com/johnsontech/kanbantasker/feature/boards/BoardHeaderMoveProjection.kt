package com.johnsontech.kanbantasker.feature.boards

/** Count changes are planned before either the header or task actor is published. */
internal object BoardHeaderMoveProjection {
    fun create(
        current: BoardHeaderWindowState,
        sourceColumnId: Int,
        confirmed: BoardCommittedMove,
    ): BoardHeaderWindowState? {
        val intent = confirmed.intent
        if (!current.loaded || current.collectionVersion != intent.collectionVersion) return null
        val ids = current.items.map { it.column.id }.toSet()
        if (!ids.containsAll(setOf(sourceColumnId, intent.effectiveColumnId))) return null
        val rows =
            current.items.map { row ->
                row.copy(taskCount = row.taskCount + delta(row.column.id, sourceColumnId, intent.effectiveColumnId))
            }
        if (rows.any { it.taskCount < 0 }) return null
        return current.copy(items = rows, collectionVersion = confirmed.receipt.collectionVersion, loading = false, error = null)
    }

    private fun delta(
        columnId: Int,
        sourceColumnId: Int,
        targetColumnId: Int,
    ): Int = (if (columnId == targetColumnId) 1 else 0) - (if (columnId == sourceColumnId) 1 else 0)
}
