package com.johnsontech.kanbantasker.core.model

data class ListItemPageQuery(
    val workspaceId: Int,
    val listId: Int,
    val query: String = "",
    val includeCompleted: Boolean = true,
    val order: ListItemPageOrder = ListItemPageOrder.MANUAL,
    val anchorItemId: Int? = null,
    val beforeItemId: Int? = null,
)

enum class ListItemPageOrder(
    val wireValue: String,
) {
    MANUAL("Manual"),
    DUE("Due"),
}
