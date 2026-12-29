package com.johnsontech.kanbantasker.core.model

data class ListCardPageQuery(
    val workspaceId: Int,
    val query: String = "",
    val includeCompleted: Boolean = true,
    val order: ListItemPageOrder = ListItemPageOrder.MANUAL,
    val anchorListId: Int? = null,
    val beforeListId: Int? = null,
)
