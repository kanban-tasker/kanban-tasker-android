package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.ListTagGroupKey

data class ListVisibleWindowState(
    val items: ListItemPagingState? = null,
    val tags: ListTagPagingState? = null,
    val groupItems: Map<ListTagGroupKey, ListItemPagingState> = emptyMap(),
    val expansionLimitReached: Boolean = false,
)
