package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.KanbanColumn

data class MoveTargetUiState(
    val generation: Long = 0,
    val task: BoardTaskSummary? = null,
    val sourceColumn: KanbanColumn? = null,
    val targetColumnId: Int? = null,
    val targetToken: Long = 0,
    val headers: BoardHeaderWindowState = BoardHeaderWindowState(),
    val source: BoardTaskWindowState = BoardTaskWindowState(),
    val target: BoardTaskWindowState = BoardTaskWindowState(),
    val saving: Boolean = false,
    val error: AppError? = null,
) {
    val active: Boolean get() = task != null
    val reading: Boolean get() = headers.loading || source.loading || target.loading
    val canSelect: Boolean get() = !saving && !reading && error == null
    val ready: Boolean get() = active && !saving && error == null && coherentVersion != null
    internal val coherentVersion: String?
        get() {
            if (!headers.loaded || headers.loading || headers.error != null) return null
            val version = headers.collectionVersion ?: return null
            if (!source.matches(version) || !target.matches(version) || source.items.none { it.id == task?.id }) return null
            return version.takeIf { headers.items.any { it.column.id == targetColumnId } }
        }

    private fun BoardTaskWindowState.matches(version: String): Boolean = loaded && !loading && error == null && collectionVersion == version
}
