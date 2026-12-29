package com.johnsontech.kanbantasker.core.model

import java.time.OffsetDateTime

data class TodayPageQuery(
    val scope: AgendaScope,
    val workspaceId: Int,
    val dayStart: OffsetDateTime,
    val order: TodayPageOrder = TodayPageOrder.DEFAULT,
)

enum class TodayPageOrder {
    DEFAULT,
    WIDGET,
}

enum class TodayTaskPageSection(
    val wireValue: String,
) {
    DUE("today-due"),
    OVERDUE("today-overdue"),
}

data class TodayWindowAnchors(
    val due: Int? = null,
    val overdue: Int? = null,
) {
    init {
        require(due == null || due > 0)
        require(overdue == null || overdue > 0)
    }

    fun forSection(section: TodayTaskPageSection): Int? = if (section == TodayTaskPageSection.DUE) due else overdue
}

data class TodayTaskPageQuery(
    val today: TodayPageQuery,
    val section: TodayTaskPageSection,
    val cursor: String? = null,
    val anchorTaskId: Int? = null,
    val beforeTaskId: Int? = null,
) {
    init {
        require(anchorTaskId == null || anchorTaskId > 0)
        require(beforeTaskId == null || beforeTaskId > 0)
        require(anchorTaskId == null || beforeTaskId == null)
    }
}

data class TodayPageSummary(
    val upcoming: List<KanbanTask>,
    val highPriority: List<KanbanTask>,
    val listItemsDueToday: List<TaskListItem>,
    val dueTodayCount: Int,
    val overdueCount: Int,
    val collectionVersion: String,
)

sealed interface TodayPageRead {
    data class Paged(
        val summary: TodayPageSummary,
        val due: CollectionPage<KanbanTask>,
        val overdue: CollectionPage<KanbanTask>,
    ) : TodayPageRead

    /** No mixed-revision rows may be displayed. The UI applies its bounded stale-refresh policy. */
    data object Changed : TodayPageRead
}
