package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.TaskTag

data class TagCatalogWindowState(
    val items: List<TaskTag> = emptyList(),
    val query: String = "",
    val totalCount: Int? = null,
    val collectionVersion: String? = null,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val hasEarlier: Boolean = false,
    val hasMore: Boolean = false,
    val error: AppError? = null,
    val retryNotBeforeMillis: Long = 0,
    val generation: Long = 0,
)
