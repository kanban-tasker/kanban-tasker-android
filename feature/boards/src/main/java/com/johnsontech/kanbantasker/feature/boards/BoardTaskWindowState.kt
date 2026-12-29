package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary

data class BoardTaskWindowState(
    val items: List<BoardTaskSummary> = emptyList(),
    val totalCount: Int? = null,
    val collectionVersion: String? = null,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val hasMore: Boolean = false,
    val hasEarlier: Boolean = false,
    val error: AppError? = null,
    val retryNotBeforeMillis: Long = 0,
    val restore: BoardTaskViewport? = null,
    val restoreVersion: Long = 0,
    val interactionVersion: Long = 0,
    val readVersion: Long = 0,
)
