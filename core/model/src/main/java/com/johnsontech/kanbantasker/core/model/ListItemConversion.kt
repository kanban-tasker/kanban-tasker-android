package com.johnsontech.kanbantasker.core.model

data class ListItemConversion(
    val workspaceId: Int,
    val listId: Int,
    val itemId: Int,
    val boardId: Int,
    val columnName: String?,
    val expectedColumnId: Int? = null,
    val operationId: String? = null,
)
