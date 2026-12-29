package com.johnsontech.kanbantasker.core.model

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

data class SchedulePageQuery(
    val agenda: AgendaQuery,
    val from: OffsetDateTime,
    val to: OffsetDateTime,
    val zoneId: ZoneId = ZoneId.systemDefault(),
)

data class SchedulePreparation(
    val projectionId: String,
    val status: String,
    val processedTaskCount: Int,
    val occurrenceCount: Int,
    val code: String?,
)

sealed interface SchedulePageRead {
    data class Preparing(
        val preparation: SchedulePreparation,
        val retryAfterMillis: Long,
    ) : SchedulePageRead

    data class Ready(
        val projectionId: String,
        val page: CollectionPage<ScheduleOccurrence>,
    ) : SchedulePageRead
}

enum class ScheduleFacetKind(
    val wireValue: String,
) {
    BOARDS("boards"),
    COLUMNS("columns"),
    TAGS("tags"),
    PRIORITIES("priorities"),
}

data class ScheduleFacet(
    val value: String,
    val boardId: Int? = null,
    val workspaceId: Int? = null,
)

data class ScheduleDaysQuery(
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val zoneId: ZoneId,
)

data class ScheduleDaysSummary(
    val projectionId: String,
    val counts: Map<LocalDate, Int>,
    val collectionVersion: String,
)
