package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.KanbanColumn

data class EditorCatalogViewport(
    val id: Int,
    val offset: Int,
    val generation: Long,
    val publication: Long,
    val input: Long = 0,
)

data class TaskEditorColumnWindowState(
    val items: List<KanbanColumn> = emptyList(),
    val query: String = "",
    val totalCount: Int? = null,
    val collectionVersion: String? = null,
    val generation: Long = 0,
    val publication: Long = 0,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val hasEarlier: Boolean = false,
    val hasMore: Boolean = false,
    val error: AppError? = null,
    val retryAt: Long = 0,
    val viewport: EditorCatalogViewport? = null,
)
