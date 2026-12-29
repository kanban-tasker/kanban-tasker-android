package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.serialization.Serializable

@Serializable
data class AgendaBoardOptionWire(
    val id: Int,
    val workspaceId: Int,
    val workspaceName: String,
    val name: String,
)

@Serializable
data class GroupedAgendaSummaryWire(
    val totalCount: Int,
    val matchingCount: Int,
    val openCount: Int,
    val overdueCount: Int,
    val highCount: Int,
    val collectionVersion: String,
)

@Serializable
data class AgendaGroupWire(
    val key: String,
    val title: String,
    val totalCount: Int,
    val workspaceId: Int? = null,
    val boardId: Int? = null,
)

@Serializable
data class AgendaGroupPreviewWire(
    val groupKey: String,
    val tasks: CollectionPageWire<KanbanTask>,
)

@Serializable
data class GroupedAgendaViewWire(
    val summary: GroupedAgendaSummaryWire,
    val groups: CollectionPageWire<AgendaGroupWire>,
    val previews: List<AgendaGroupPreviewWire>,
)
