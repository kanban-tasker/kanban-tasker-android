package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.KanbanColumn

data class ColumnChoiceState(
    val workspaceId: Int? = null,
    val boardId: Int? = null,
    val query: String = "",
    val items: List<KanbanColumn> = emptyList(),
    val totalCount: Int? = null,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val hasMore: Boolean = false,
    val refreshRequired: Boolean = false,
    val error: AppError? = null,
    val readerGeneration: Long = 0,
)
