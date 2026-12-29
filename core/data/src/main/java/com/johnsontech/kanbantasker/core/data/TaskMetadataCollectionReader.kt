package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.TaskCatalogItemWire

// Explicit complete scalar catalogs do not hydrate child collections or establish UI memory bounds.
internal suspend fun KanbanApiService.readTaskMetadataCatalog(
    workspaceId: Int,
    boardId: Int,
    ensureCurrent: () -> Unit,
): List<KanbanTask> {
    require(workspaceId > 0 && boardId > 0)
    val rows =
        readCompleteCollection(ensureCurrent) { cursor ->
            taskCatalogPage(workspaceId, boardId, true, cursor, 100, true)
        }
    require(rows.map { it.id }.toSet().size == rows.size) { "Task metadata contains duplicate identities." }
    return rows.map { item -> requireFullTask(item, boardId) }
}

private fun requireFullTask(
    item: TaskCatalogItemWire,
    boardId: Int,
): KanbanTask {
    val full = requireNotNull(item.metadata) { "Complete task metadata is missing." }
    requireNotNull(full.description) { "Complete editable task description is missing." }
    require(item.id > 0 && item.id == full.id && item.boardId == boardId && full.boardId == boardId) {
        "Complete task metadata has a different identity."
    }
    require(
        item.title == full.title &&
            item.category == full.category &&
            item.positionKey == full.positionKey &&
            item.isArchived == full.isArchived,
    ) { "Complete task metadata does not match its collection item." }
    require(item.stepCount >= 0 && item.completedStepCount in 0..item.stepCount) { "Task collection counts are invalid." }
    return full.copy(checklistCount = item.stepCount, completedChecklistCount = item.completedStepCount)
}
