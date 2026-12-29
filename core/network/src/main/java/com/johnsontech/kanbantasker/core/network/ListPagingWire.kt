package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListItem
import kotlinx.serialization.Serializable

@Serializable
data class ListCatalogWire(
    val items: List<ListSummaryWire>,
    val collectionVersion: String,
    val nextCursor: String? = null,
    val totalCount: Int? = null,
    val counts: WorkspaceCountsWire? = null,
    val isAnchoredWindow: Boolean = false,
    val listCardCounts: ListCardCountsWire? = null,
)

@Serializable
data class ListCardCountsWire(
    val matchedItemCount: Int,
)

@Serializable
data class ListSummaryWire(
    val id: Int,
    val workspaceId: Int?,
    val name: String,
    val notesPreview: String,
    val colorHex: String,
    val iconKey: String,
    val sortOrder: Int,
    val itemCount: Int,
    val completedItemCount: Int,
    val archivedAt: InstantValue? = null,
    val createdAt: InstantValue? = null,
    val updatedAt: InstantValue? = null,
    val metadata: TaskList? = null,
)

@Serializable
data class ListItemPageWire(
    val items: List<TaskListItem>,
    val collectionVersion: String,
    val nextCursor: String? = null,
    val totalCount: Int? = null,
    val itemCounts: ListItemCountsWire? = null,
    val tagDisplay: List<TagDisplayWire>? = null,
    val isAnchoredWindow: Boolean = false,
)

@Serializable
data class ListItemCountsWire(
    val openCount: Int,
    val completedCount: Int,
)
