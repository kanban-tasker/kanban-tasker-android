package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleDaysQuery
import com.johnsontech.kanbantasker.core.model.ScheduleDaysSummary
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.SchedulePageQuery
import com.johnsontech.kanbantasker.core.model.SchedulePreparation
import java.time.LocalDate
import java.time.ZoneId

data class SchedulerPagedRequest(
    val query: SchedulePageQuery,
    val days: ScheduleDaysQuery,
    val selectedDay: LocalDate?,
)

data class SchedulerPagedContent(
    val request: SchedulerPagedRequest,
    val projectionId: String? = null,
    val summary: ScheduleDaysSummary? = null,
    val page: CollectionPage<ScheduleOccurrence>? = null,
    val preparation: SchedulePreparation? = null,
    val invalidated: Boolean = false,
    val loadingMore: Boolean = false,
    val retryAtMillis: Long = 0,
    val visitedCursors: Set<String> = emptySet(),
) {
    fun pendingFor(request: SchedulerPagedRequest): Boolean = this.request == request && !invalidated && preparation != null

    fun cannotContinue(now: Long): Boolean = loadingMore || invalidated || retryAtMillis > now

    fun retainMonthFor(next: SchedulerPagedRequest): Boolean =
        !invalidated && summary != null && request.query == next.query && request.selectedDay != null && next.selectedDay != null
}

internal fun SchedulerUiState.pagedRequest(zone: ZoneId): SchedulerPagedRequest {
    val dates = SchedulerPresentationPolicy.visibleDates(mode, selectedDate, CalendarPresentationPolicy.firstDayOfWeek())
    val from = dates.first().atStartOfDay(zone).toOffsetDateTime()
    val to =
        dates
            .last()
            .plusDays(1)
            .atStartOfDay(zone)
            .toOffsetDateTime()
    val options =
        AgendaQuery(
            scope = if (allWorkspaces) AgendaScope.ALL else AgendaScope.CURRENT,
            workspaceId = selectedWorkspaceId.takeUnless { allWorkspaces },
            boardId = filters.boardId,
            from = InstantValue(from.toInstant()),
            to = InstantValue(to.toInstant()),
            query = filters.query.ifBlank { null },
            priority = filters.priority,
            columnName = filters.columnName,
            tag = filters.tag,
            displayMode = filters.displayMode,
            includeArchived = filters.includeArchived,
            excludeCompleted = filters.excludeCompleted,
            timeZoneId = zone.id,
        )
    return SchedulerPagedRequest(
        SchedulePageQuery(options, from, to, zone),
        ScheduleDaysQuery(dates.first(), dates.last().plusDays(1), zone),
        selectedDate.takeIf { mode == SchedulerMode.MONTH },
    )
}
