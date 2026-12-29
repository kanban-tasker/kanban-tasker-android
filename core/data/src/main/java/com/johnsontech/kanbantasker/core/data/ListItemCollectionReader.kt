package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.network.KanbanApiService

// Non-UI complete-catalog consumers still use the canonical paged transport.
internal suspend fun KanbanApiService.readListItemCatalog(
    workspaceId: Int,
    listId: Int,
    ensureCurrent: () -> Unit = {},
): List<TaskListItem> {
    require(workspaceId > 0 && listId > 0)
    val items = readCompleteCollection(ensureCurrent) { cursor -> listItems(workspaceId, listId, cursor) }
    require(items.all { it.id > 0 && it.listId == listId && (it.workspaceId == null || it.workspaceId == workspaceId) })
    require(items.distinctBy { it.id }.size == items.size)
    return items
}
