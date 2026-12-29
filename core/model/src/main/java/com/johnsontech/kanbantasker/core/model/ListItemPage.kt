package com.johnsontech.kanbantasker.core.model

data class ListItemPage(
    val page: CollectionPage<TaskListItem>,
    val openCount: Int? = null,
    val completedCount: Int? = null,
    val isAnchoredWindow: Boolean = false,
)
