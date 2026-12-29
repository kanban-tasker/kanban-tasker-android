package com.johnsontech.kanbantasker.feature.workspaces

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState

data class WorkspaceCatalogState(
    val items: List<Workspace> = emptyList(),
    val query: String = "",
    val loading: Boolean = true,
    val nextCursor: String? = null,
    val totalCount: Int? = null,
    val refreshRequired: Boolean = false,
    val error: AppError? = null,
    val isAnchoredWindow: Boolean = false,
    val anchorMissing: Boolean = false,
    val restoreViewport: WorkspaceViewport? = null,
    val restoreGeneration: Long = 0,
    val hasMore: Boolean = nextCursor != null,
    val hasEarlier: Boolean = false,
    val window: WorkspaceChoiceState = WorkspaceChoiceState(),
)
