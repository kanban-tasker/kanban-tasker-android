package com.johnsontech.kanbantasker.core.model

/** Discovery data is not an editable board. Load metadata before editing or displaying full notes. */
data class BoardCatalogItem(
    val id: Int,
    val workspaceId: Int,
    val name: String,
    val notesPreview: String,
    val createdAt: InstantValue? = null,
    val archivedAt: InstantValue? = null,
    val taskCount: Int? = null,
    val legacyDetails: Board? = null,
)
