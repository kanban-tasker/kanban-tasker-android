package com.johnsontech.kanbantasker.core.model

import java.time.LocalDate
import java.time.ZoneId

data class CalendarPageQuery(
    val workspaceId: Int,
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val zoneId: ZoneId,
)

data class CalendarPageSummary(
    val counts: Map<LocalDate, Int>,
    val collectionVersion: String,
)

/** One revision-bound real-task position within the canonical civil-day collection. */
data class CalendarTaskPageQuery(
    val calendar: CalendarPageQuery,
    val date: LocalDate,
    val collectionVersion: String,
    val cursor: String? = null,
    val anchorTaskId: Int? = null,
    val beforeTaskId: Int? = null,
)

sealed interface CalendarPageRead {
    data class Paged(
        val summary: CalendarPageSummary,
        val tasks: CollectionPage<KanbanTask>,
    ) : CalendarPageRead

    data object Changed : CalendarPageRead
}
