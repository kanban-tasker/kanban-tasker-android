package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.Workspace
import kotlinx.serialization.Serializable

@Serializable
data class WorkspacePageWire(
    val items: List<Workspace>,
    val nextCursor: String? = null,
    val collectionVersion: String,
    val totalCount: Int? = null,
    val counts: WorkspaceCountsWire? = null,
    val isAnchoredWindow: Boolean = false,
)

@Serializable
data class WorkspaceCountsWire(
    val activeCount: Int,
    val archivedCount: Int,
)
