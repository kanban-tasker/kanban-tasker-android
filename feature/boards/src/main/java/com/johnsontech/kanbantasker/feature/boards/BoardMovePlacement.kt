package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.KanbanColumn

internal data class BoardMovePlacement(
    val sourceColumnId: Int,
    val task: BoardTaskSummary,
    val targetColumn: KanbanColumn,
    val target: BoardTaskWindowState,
)
