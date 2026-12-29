package com.johnsontech.kanbantasker.core.model

data class ListItemMove(
    val workspaceId: Int,
    val listId: Int,
    val itemId: Int,
    val direction: Int,
    val collectionVersion: String,
)
