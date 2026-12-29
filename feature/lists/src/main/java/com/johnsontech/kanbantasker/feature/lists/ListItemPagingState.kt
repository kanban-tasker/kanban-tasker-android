package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.TaskListItem

data class ListItemPagingState(
    val items: List<TaskListItem> = emptyList(),
    val totalCount: Int? = null,
    val openCount: Int? = null,
    val completedCount: Int? = null,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val moving: Boolean = false,
    val hasMore: Boolean = false,
    val windowLimitReached: Boolean = false,
    val refreshRequired: Boolean = false,
    val isAnchoredWindow: Boolean = false,
    val error: AppError? = null,
    val restoredItemId: Int? = null,
    val hasEarlier: Boolean = false,
    val publication: Long = 0,
    val restoreGeneration: Long = 0,
) {
    val canAdvance: Boolean
        get() = !loading && !moving && !refreshRequired && error == null
}
