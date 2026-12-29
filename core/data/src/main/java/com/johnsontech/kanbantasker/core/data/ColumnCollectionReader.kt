package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal suspend fun KanbanApiService.readConfiguredColumnCatalog(
    workspaceId: Int,
    boardId: Int,
    ensureCurrent: () -> Unit = {},
): List<KanbanColumn> {
    require(workspaceId > 0 && boardId > 0)
    val items = readCompleteCollection(ensureCurrent) { cursor -> columns(workspaceId, boardId, cursor) }
    val full =
        items.map { item ->
            val details = requireNotNull(item.details) { "Complete configured column details are unavailable." }
            require(item.id > 0 && item.id == details.id && item.boardId == boardId && details.boardId == boardId)
            require(item.name == details.columnName && item.position == details.position)
            details
        }
    require(full.distinctBy { it.id }.size == full.size)
    return full
}
