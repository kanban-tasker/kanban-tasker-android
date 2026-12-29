package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.CollectionOwner

/** Captured by rendered actions so an old row cannot act in a replacement account or query. */
data class ListPageSession(
    val owner: CollectionOwner,
    val workspaceId: Int,
    val generation: Long,
)

data class ListPageTarget(
    val session: ListPageSession,
    val listId: Int,
)

data class ListsPagingState(
    val session: ListPageSession? = null,
    val catalog: ListCardPagingState = ListCardPagingState(),
    val windows: Map<Int, ListVisibleWindowState> = emptyMap(),
)
