package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem

data class BoardChoiceState(
    val workspaceId: Int? = null,
    val query: String = "",
    val items: List<BoardCatalogItem> = emptyList(),
    val totalCount: Int? = null,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val hasMore: Boolean = false,
    val refreshRequired: Boolean = false,
    val error: AppError? = null,
    val readerGeneration: Long = 0,
    val collectionVersion: String? = null,
    val publication: Long = 0,
    val hasEarlier: Boolean = false,
    val viewport: BoardChoiceViewport? = null,
    val activeCount: Int? = null,
    val archivedCount: Int? = null,
)

data class BoardChoiceViewport(
    val id: Int,
    val offset: Int,
    val readerGeneration: Long,
    val publication: Long,
)
