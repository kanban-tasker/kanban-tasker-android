package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner

/** Task-free header window; task actors remain independently bounded to composed columns. */
data class BoardHeaderWindowState(
    val items: List<BoardColumnSummary> = emptyList(),
    val totalCount: Long? = null,
    val matchedTaskCount: Long? = null,
    val collectionVersion: String? = null,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val hasEarlier: Boolean = false,
    val hasMore: Boolean = false,
    val error: AppError? = null,
    val retryNotBeforeMillis: Long = 0,
    val interactionVersion: Long = 0,
    val readVersion: Long = 0,
)

internal data class BoardHeaderSelection(
    val owner: CollectionOwner,
    val workspaceId: Int,
    val boardId: Int,
    val filters: BoardColumnPageQuery = BoardColumnPageQuery(),
)

internal data class BoardHeaderViewport(
    val columnId: Int,
    val offset: Int,
)
