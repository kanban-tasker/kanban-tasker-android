package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.InstantValue
import kotlinx.serialization.Serializable

@Serializable
data class BoardCatalogWire(
    val items: List<BoardSummaryWire>,
    val nextCursor: String? = null,
    val collectionVersion: String,
    val totalCount: Int? = null,
    val counts: WorkspaceCountsWire? = null,
    val isAnchoredWindow: Boolean = false,
)

@Serializable
data class BoardSummaryWire(
    val id: Int,
    val workspaceId: Int?,
    val name: String,
    val notesPreview: String,
    val createdAt: InstantValue? = null,
    val archivedAt: InstantValue? = null,
    val taskCount: Int,
    val metadata: Board? = null,
)
