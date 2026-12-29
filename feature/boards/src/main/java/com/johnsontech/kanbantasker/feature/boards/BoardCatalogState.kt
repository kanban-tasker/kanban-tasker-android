package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem

data class BoardCatalogState(
    val workspaceId: Int? = null,
    val items: List<BoardCatalogItem> = emptyList(),
    val query: String = "",
    val loading: Boolean = false,
    val totalCount: Int? = null,
    val allBoardCount: Int? = null,
    val nextCursor: String? = null,
    val error: AppError? = null,
    val refreshRequired: Boolean = false,
    val isAnchoredWindow: Boolean = false,
    val anchorMissing: Boolean = false,
    val restoreViewport: BoardCatalogViewport? = null,
    val restoreGeneration: Long = 0,
    val readerGeneration: Long = 0,
)

data class BoardCatalogViewport(
    val boardId: Int,
    val scrollOffset: Int,
)
