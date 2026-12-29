package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskDueDate
import java.time.ZoneId

internal object BoardPresentationPolicy {
    fun visibleTasks(
        tasks: List<KanbanTask>,
        search: String,
        showArchived: Boolean,
        sort: BoardTaskSort,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<KanbanTask> =
        tasks
            .asSequence()
            .filter { showArchived || !it.isArchived }
            .filter { it.matches(search) }
            .let { values -> sort(values, sort, zoneId) }
            .toList()

    fun visibleColumns(
        columns: List<KanbanColumn>,
        selectedColumnId: Int?,
    ): List<KanbanColumn> {
        val ordered = columns.sortedBy(KanbanColumn::position)
        return selectedColumnId?.let { id -> ordered.filter { it.id == id } } ?: ordered
    }

    fun taskCount(
        column: KanbanColumn,
        tasks: List<KanbanTask>,
    ): Int = tasks.count { it.category == column.columnName }

    fun authoritativeActiveTaskCounts(tasks: List<KanbanTask>): Map<String, Int> =
        tasks
            .asSequence()
            .filterNot(KanbanTask::isArchived)
            .groupingBy(KanbanTask::category)
            .eachCount()

    fun authoritativeInteractionTasks(tasks: List<KanbanTask>): List<KanbanTask> =
        visibleTasks(tasks, search = "", showArchived = true, sort = BoardTaskSort.MANUAL)

    fun authoritativeActiveTasks(tasks: List<KanbanTask>): List<KanbanTask> =
        visibleTasks(tasks, search = "", showArchived = false, sort = BoardTaskSort.MANUAL)

    fun canDirectReorder(
        search: String,
        sort: BoardTaskSort,
        showArchived: Boolean,
    ): Boolean = search.isBlank() && sort == BoardTaskSort.MANUAL && !showArchived

    fun reorderDisabledReason(
        search: String,
        sort: BoardTaskSort,
        showArchived: Boolean,
    ): String? =
        when {
            search.isNotBlank() -> "Clear search to reorder tasks"
            sort != BoardTaskSort.MANUAL -> "Use manual order to reorder tasks"
            showArchived -> "Hide archived tasks to reorder active tasks"
            else -> null
        }

    private fun KanbanTask.matches(search: String): Boolean {
        if (search.isBlank()) return true
        return title.contains(search, ignoreCase = true) ||
            description.orEmpty().contains(search, ignoreCase = true) ||
            tagList.any { it.contains(search, ignoreCase = true) }
    }

    private fun sort(
        tasks: Sequence<KanbanTask>,
        value: BoardTaskSort,
        zoneId: ZoneId,
    ): Sequence<KanbanTask> =
        when (value) {
            BoardTaskSort.MANUAL -> tasks.sortedBy(KanbanTask::positionKey)
            BoardTaskSort.TITLE -> tasks.sortedBy { it.title.lowercase() }
            BoardTaskSort.DUE_DATE -> tasks.sortedBy { TaskDueDate.deadline(it, zoneId) }
            BoardTaskSort.PRIORITY -> tasks.sortedBy { it.effectivePriority.rank }
        }
}
