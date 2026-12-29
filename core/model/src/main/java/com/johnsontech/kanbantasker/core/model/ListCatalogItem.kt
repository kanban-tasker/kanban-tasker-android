package com.johnsontech.kanbantasker.core.model

/** Discovery data is not a complete editable list or its item collection. */
data class ListCatalogItem(
    val id: Int,
    val workspaceId: Int,
    val name: String,
    val notesPreview: String,
    val colorHex: String,
    val iconKey: String,
    val sortOrder: Int,
    val itemCount: Int,
    val completedItemCount: Int,
    val archivedAt: InstantValue? = null,
)
