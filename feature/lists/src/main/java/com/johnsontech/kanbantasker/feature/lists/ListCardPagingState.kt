package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListCatalogItem

data class ListCardPagingState(
    val items: List<ListCatalogItem> = emptyList(),
    val totalCount: Int? = null,
    val matchedItemCount: Int? = null,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val hasMore: Boolean = false,
    val windowLimitReached: Boolean = false,
    val refreshRequired: Boolean = false,
    val isAnchoredWindow: Boolean = false,
    val error: AppError? = null,
    val restoreListId: Int? = null,
    val restoreGeneration: Long = 0,
    val hasEarlier: Boolean = false,
    val publication: Long = 0,
) {
    val canAdvance: Boolean
        get() = !loading && !refreshRequired && error == null
}

internal data class ListReadScope(
    val owner: CollectionOwner,
    val workspaceId: Int,
)
