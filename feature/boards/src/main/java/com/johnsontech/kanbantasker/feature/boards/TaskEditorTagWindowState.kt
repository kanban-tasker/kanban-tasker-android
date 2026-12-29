package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.TaskTag

data class TaskEditorTagWindowState(
    val items: List<TaskTag> = emptyList(),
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
