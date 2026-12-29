package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.TaskListItem

internal data class ListConversionTarget(
    val workspaceId: Int,
    val listId: Int,
    val itemId: Int,
    val boardId: Int,
    val columnId: Int,
)

internal data class ListConversionSelection(
    val item: TaskListItem,
    val board: Board,
    val column: KanbanColumn,
)
