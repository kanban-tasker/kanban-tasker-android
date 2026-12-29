package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Workspace

data class WorkspaceChoiceState(
    val items: List<Workspace> = emptyList(),
    val query: String = "",
    val loading: Boolean = false,
    val totalCount: Int? = null,
    val hasMore: Boolean = false,
    val error: AppError? = null,
    val readerGeneration: Long = 0,
    val refreshRequired: Boolean = false,
    val publication: Long = 0,
    val collectionVersion: String? = null,
    val activeCount: Int? = null,
    val archivedCount: Int? = null,
    val hasEarlier: Boolean = false,
    val nextCursor: String? = null,
    val viewport: WorkspaceChoiceViewport? = null,
    val restoreViewport: WorkspaceChoiceViewport? = null,
    val restoreGeneration: Long = 0,
    val isAnchoredWindow: Boolean = false,
    val anchorMissing: Boolean = false,
)
