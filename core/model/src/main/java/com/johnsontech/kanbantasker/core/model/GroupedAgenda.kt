package com.johnsontech.kanbantasker.core.model

import java.time.Instant

enum class AgendaGrouping(
    val wireValue: String,
) {
    DUE("due"),
    BOARD("board"),
    PRIORITY("priority"),
    COLUMN("column"),
}

data class GroupedAgendaQuery(
    val scope: AgendaScope,
    val workspaceId: Int?,
    val grouping: AgendaGrouping,
    val timeZoneId: String,
    val asOf: Instant,
    val boardId: Int? = null,
    val query: String = "",
    val priority: String = "",
    val includeArchived: Boolean = false,
    val collectionVersion: String? = null,
    val anchorGroupKey: String? = null,
    val beforeGroupKey: String? = null,
    val anchorTaskId: Int? = null,
    val beforeTaskId: Int? = null,
    val pageSize: Int = 8,
)

data class AgendaBoardWindowQuery(
    val agenda: AgendaQuery,
    val collectionVersion: String? = null,
    val anchorBoardId: Int? = null,
    val beforeBoardId: Int? = null,
)

data class GroupedAgendaSummary(
    val totalCount: Int,
    val matchingCount: Int,
    val openCount: Int,
    val overdueCount: Int,
    val highCount: Int,
    val collectionVersion: String,
)

data class AgendaGroupSummary(
    val key: String,
    val title: String,
    val totalCount: Int,
    val workspaceId: Int? = null,
    val boardId: Int? = null,
)

data class AgendaGroupPreview(
    val groupKey: String,
    val tasks: CollectionPage<KanbanTask>,
)

sealed interface GroupedAgendaRead {
    data class Paged(
        val summary: GroupedAgendaSummary,
        val groups: CollectionPage<AgendaGroupSummary>,
        val previews: List<AgendaGroupPreview>,
    ) : GroupedAgendaRead
}

data class AgendaBoardOption(
    val id: Int,
    val workspaceId: Int,
    val workspaceName: String,
    val name: String,
)
