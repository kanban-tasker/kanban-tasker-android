package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.KanbanColumn

data class ColumnManagerUiState(
    val authoritativeOrder: List<Int> = emptyList(),
    val draftOrder: List<Int> = emptyList(),
    val saving: Boolean = false,
    val error: AppError? = null,
    val discardConfirmationVisible: Boolean = false,
    val readRequired: Boolean = false,
) {
    val dirty: Boolean get() = draftOrder != authoritativeOrder
    val canSave: Boolean get() = dirty && !saving && !readRequired

    fun move(
        columnId: Int,
        delta: Int,
    ): ColumnManagerUiState {
        if (saving) return this
        val reordered = draftOrder.moveBy(columnId, delta) ?: return this
        return copy(draftOrder = reordered, error = null)
    }

    fun rebase(authoritative: List<Int>): ColumnManagerUiState =
        copy(
            authoritativeOrder = authoritative,
            draftOrder = rebaseOrder(authoritativeOrder, draftOrder, authoritative),
        )

    fun orderedColumns(columns: List<KanbanColumn>): List<KanbanColumn> {
        val byId = columns.associateBy(KanbanColumn::id)
        return draftOrder.mapNotNull(byId::get)
    }

    companion object {
        fun from(columns: List<KanbanColumn>): ColumnManagerUiState {
            val order = columns.sortedBy(KanbanColumn::position).map(KanbanColumn::id)
            return ColumnManagerUiState(authoritativeOrder = order, draftOrder = order)
        }
    }
}

data class TaskReorderUiState(
    val columnId: Int? = null,
    val columnName: String = "",
    val window: BoardTaskWindowState = BoardTaskWindowState(),
    val authoritativeTaskIds: List<Int> = emptyList(),
    val draftTaskIds: List<Int> = emptyList(),
    val saving: Boolean = false,
    val readRequired: Boolean = false,
    val error: AppError? = null,
    val discardConfirmationVisible: Boolean = false,
) {
    val visible: Boolean get() = columnId != null
    val dirty: Boolean get() = draftTaskIds != authoritativeTaskIds
    val canSave: Boolean get() = visible && dirty && !saving && ready
    val ready: Boolean get() = window.loaded && !window.loading && window.error == null && !readRequired

    fun move(
        taskId: Int,
        delta: Int,
    ): TaskReorderUiState {
        if (saving || !ready) return this
        val reordered = draftTaskIds.moveBy(taskId, delta) ?: return this
        return copy(draftTaskIds = reordered, error = null)
    }

    fun rebase(next: BoardTaskWindowState): TaskReorderUiState {
        if (!next.loaded || saving) return copy(window = next, error = next.error ?: error)
        val authoritative = next.items.map { it.id }
        return copy(
            window = next,
            authoritativeTaskIds = authoritative,
            draftTaskIds = rebaseOrder(authoritativeTaskIds, draftTaskIds, authoritative),
            readRequired = if (next.loading) readRequired else next.error != null,
            error = if (next.loading) error else next.error,
        )
    }

    fun orderedTasks(): List<BoardTaskSummary> {
        val tasksById = window.items.associateBy { it.id }
        return draftTaskIds.mapNotNull(tasksById::get)
    }
}

internal fun rebaseOrder(
    previousAuthoritative: List<Int>,
    draft: List<Int>,
    authoritative: List<Int>,
): List<Int> {
    if (draft == previousAuthoritative) return authoritative
    val valid = authoritative.toSet()
    val retained = draft.filter(valid::contains).distinct()
    return retained + authoritative.filterNot(retained.toSet()::contains)
}

private fun List<Int>.moveBy(
    id: Int,
    delta: Int,
): List<Int>? {
    val source = indexOf(id)
    if (source < 0 || isEmpty()) return null
    val destination = (source + delta).coerceIn(indices)
    if (source == destination) return null
    return toMutableList().apply { add(destination, removeAt(source)) }
}
