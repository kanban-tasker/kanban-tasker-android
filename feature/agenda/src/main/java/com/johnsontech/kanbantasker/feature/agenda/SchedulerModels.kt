package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.ScheduleAgenda
import com.johnsontech.kanbantasker.core.model.ScheduleDisplayMode
import com.johnsontech.kanbantasker.core.model.ScheduleFacetKind
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class SchedulerMode { DAY, WEEK, WORK_WEEK, MONTH }

data class SchedulerBoardOption(
    val id: Int,
    val name: String,
    val workspaceId: Int? = null,
)

data class SchedulerFilterOptions(
    val boards: List<SchedulerBoardOption> = emptyList(),
    val columns: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val priorities: List<String> = emptyList(),
) {
    fun merge(agenda: ScheduleAgenda): SchedulerFilterOptions {
        val discoveredBoards =
            agenda.occurrences.map {
                SchedulerBoardOption(it.boardId, it.boardName.ifBlank { "Board ${it.boardId}" }, it.workspaceId)
            }
        val discoveredColumns = agenda.occurrences.map(ScheduleOccurrence::columnName).filter(String::isNotBlank)
        val discoveredTags =
            agenda.occurrences.flatMap { occurrence ->
                occurrence.tags
                    .split(',')
                    .map(String::trim)
                    .filter(String::isNotBlank)
            }
        val discoveredPriorities = agenda.occurrences.map(ScheduleOccurrence::priority).filter(String::isNotBlank)
        return SchedulerFilterOptions(
            boards = (boards + discoveredBoards).distinctBy(SchedulerBoardOption::id).sortedBy { it.name.lowercase() },
            columns = (columns + discoveredColumns).distinctBy(String::lowercase).sortedBy(String::lowercase),
            tags = (tags + discoveredTags).distinctBy(String::lowercase).sortedBy(String::lowercase),
            priorities = (priorities + discoveredPriorities).distinctBy(String::lowercase).sortedBy(::priorityRank),
        )
    }

    private fun priorityRank(value: String): Int =
        when (value.lowercase()) {
            "critical" -> 0
            "high" -> 1
            "medium" -> 2
            "low" -> 3
            "none" -> 4
            else -> 5
        }
}

data class SchedulerFilters(
    val query: String = "",
    val boardId: Int? = null,
    val columnName: String? = null,
    val tag: String? = null,
    val priority: String? = null,
    val displayMode: ScheduleDisplayMode = ScheduleDisplayMode.ALL,
    val includeArchived: Boolean = false,
    val excludeCompleted: Boolean = true,
) {
    val activeCount: Int
        get() =
            listOfNotNull(
                query.takeIf(String::isNotBlank),
                boardId,
                columnName,
                tag,
                priority,
                displayMode.takeUnless { it == ScheduleDisplayMode.ALL },
                includeArchived.takeIf { it },
                excludeCompleted.takeUnless { it },
            ).size
}

data class SchedulerUiState(
    val pagedContent: SchedulerPagedContent? = null,
    val facetPages: Map<ScheduleFacetKind, SchedulerFacetState> = emptyMap(),
    val agenda: ScheduleAgenda? = null,
    val selectedWorkspaceId: Int? = null,
    val allWorkspaces: Boolean = false,
    val selectedDate: LocalDate = LocalDate.now(),
    val today: LocalDate = LocalDate.now(),
    val zoneId: ZoneId = ZoneId.systemDefault(),
    val mode: SchedulerMode = SchedulerMode.WEEK,
    val filters: SchedulerFilters = SchedulerFilters(),
    val draftFilters: SchedulerFilters = SchedulerFilters(),
    val filterOptions: SchedulerFilterOptions = SchedulerFilterOptions(),
    val filterSheetOpen: Boolean = false,
    val active: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

internal fun SchedulerUiState.withCalendarZone(zone: ZoneId): SchedulerUiState {
    val currentDate = LocalDate.now(zone)
    return if (zoneId == zone && today == currentDate) this else copy(zoneId = zone, today = currentDate)
}

data class SchedulerSlotTarget(
    val workspaceId: Int,
    val boardId: Int,
    val startsAt: Instant,
    val endsAt: Instant,
)

object SchedulerPresentationPolicy {
    fun visibleDates(
        mode: SchedulerMode,
        selectedDate: LocalDate,
        firstDayOfWeek: java.time.DayOfWeek,
    ): List<LocalDate> =
        when (mode) {
            SchedulerMode.DAY -> listOf(selectedDate)
            SchedulerMode.WEEK -> SchedulerMath.weekDays(selectedDate, workWeek = false, firstDayOfWeek)
            SchedulerMode.WORK_WEEK -> SchedulerMath.weekDays(selectedDate, workWeek = true)
            SchedulerMode.MONTH -> SchedulerMath.monthCells(YearMonth.from(selectedDate), firstDayOfWeek)
        }

    fun range(
        mode: SchedulerMode,
        selectedDate: LocalDate,
        zoneId: ZoneId,
        firstDayOfWeek: java.time.DayOfWeek,
    ): ClosedOpenInstantRange {
        val dates = visibleDates(mode, selectedDate, firstDayOfWeek)
        return ClosedOpenInstantRange(
            from =
                dates
                    .first()
                    .atStartOfDay(zoneId)
                    .toInstant(),
            to =
                dates
                    .last()
                    .plusDays(1)
                    .atStartOfDay(zoneId)
                    .toInstant(),
        )
    }

    fun moveDate(
        mode: SchedulerMode,
        selectedDate: LocalDate,
        delta: Long,
    ): LocalDate =
        when (mode) {
            SchedulerMode.DAY -> selectedDate.plusDays(delta)
            SchedulerMode.WEEK, SchedulerMode.WORK_WEEK -> selectedDate.plusWeeks(delta)
            SchedulerMode.MONTH -> selectedDate.plusMonths(delta)
        }

    fun slotTarget(
        state: SchedulerUiState,
        date: LocalDate,
        minuteOfDay: Int,
        zoneId: ZoneId,
    ): SchedulerSlotTarget? {
        val boardId = state.filters.boardId ?: return null
        val workspaceId =
            state.filterOptions.boards
                .firstOrNull { it.id == boardId }
                ?.workspaceId
                ?: state.selectedWorkspaceId
                ?: return null
        val start = date.atTime(LocalTime.MIDNIGHT).plusMinutes(minuteOfDay.coerceIn(0, LAST_SLOT_MINUTE).toLong())
        val offset = zoneId.rules.getValidOffsets(start).firstOrNull() ?: return null
        val instant = start.toInstant(offset)
        return SchedulerSlotTarget(
            workspaceId = workspaceId,
            boardId = boardId,
            startsAt = instant,
            endsAt = instant.plus(SLOT_MINUTES.toLong(), ChronoUnit.MINUTES),
        )
    }

    private const val SLOT_MINUTES = 30
    private const val LAST_SLOT_MINUTE = 23 * 60 + 30
}

internal fun LocalDate.existsIn(zone: ZoneId): Boolean = atStartOfDay(zone).toLocalDate() == this

data class ClosedOpenInstantRange(
    val from: Instant,
    val to: Instant,
)
