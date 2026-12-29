package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CalendarPageQuery
import com.johnsontech.kanbantasker.core.model.CalendarPageRead
import com.johnsontech.kanbantasker.core.model.CalendarPageSummary
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import java.time.LocalDate

internal class CalendarPageReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun read(
        query: CalendarPageQuery,
        date: LocalDate,
        anchorTaskId: Int? = null,
        ensureCurrent: () -> Unit = {},
    ): CalendarPageRead {
        val supported = capabilities.supports("calendar-days")
        ensureCurrent()
        check(supported) { "This backend does not support the required Calendar paging contract." }
        check(capabilities.supports("calendar-day-anchors") && capabilities.supports("calendar-day-before-anchors")) {
            "This backend does not support reversible Calendar task windows."
        }
        ensureCurrent()
        val parameters = query.parameters()
        val summary = readAgendaSummary(ensureCurrent, initial = anchorTaskId == null) { api.calendarDays(parameters) }
        require(summary.collectionVersion.isNotBlank() && summary.days.size <= 366)
        val counts = summary.days.associate { LocalDate.parse(it.date) to it.totalCount }
        require(counts.size == summary.days.size && counts.values.all { it >= 0 })
        require(counts.keys.all { it >= query.fromDate && it < query.toDate })
        ensureCurrent()
        val tasks = next(query, date, summary.collectionVersion, null, CalendarDaySeek(anchorTaskId))
        ensureCurrent()
        if (tasks.collectionVersion != summary.collectionVersion) return CalendarPageRead.Changed
        require(tasks.totalCount == (counts[date] ?: 0))
        return CalendarPageRead.Paged(CalendarPageSummary(counts, summary.collectionVersion), tasks)
    }

    suspend fun next(
        query: CalendarPageQuery,
        date: LocalDate,
        collectionVersion: String,
        cursor: String?,
        seek: CalendarDaySeek = CalendarDaySeek(),
    ): CollectionPage<KanbanTask> {
        require(query.workspaceId > 0 && date >= query.fromDate && date < query.toDate)
        val parameters = query.parameters().toMutableMap()
        parameters["pageSize"] = "50"
        parameters["collectionVersion"] = collectionVersion
        cursor?.let { parameters["cursor"] = it }
        seek.anchorTaskId?.let { parameters["anchorTaskId"] = it.toString() }
        seek.beforeTaskId?.let { parameters["beforeTaskId"] = it.toString() }
        val page = api.calendarDayTasks(date.toString(), parameters)
        require(page.collectionVersion.isNotBlank() && page.items.size <= 50)
        require(cursor != null || page.totalCount != null)
        require(page.nextCursor == null || page.nextCursor != cursor)
        validateCalendarTasks(page, query.workspaceId, cursor, seek.anchorTaskId, seek.beforeTaskId)
        val display = TagDisplayMapper(page.tagDisplay)
        return CollectionPage(
            page.items.map { it.copy(tagDisplay = display.resolve(it.workspaceId, it.tags)) },
            page.nextCursor,
            page.collectionVersion,
            page.totalCount,
        )
    }
}

internal data class CalendarDaySeek(
    val anchorTaskId: Int? = null,
    val beforeTaskId: Int? = null,
) {
    init {
        require(anchorTaskId == null || anchorTaskId > 0)
        require(beforeTaskId == null || beforeTaskId > 0)
        require(anchorTaskId == null || beforeTaskId == null)
    }
}

private fun validateCalendarTasks(
    page: com.johnsontech.kanbantasker.core.network.CollectionPageWire<KanbanTask>,
    workspaceId: Int,
    cursor: String?,
    anchor: Int?,
    before: Int?,
) {
    require(page.items.all { it.id > 0 && it.boardId > 0 && it.workspaceId == workspaceId })
    require(
        page.items
            .map { it.id }
            .toSet()
            .size == page.items.size,
    )
    require(page.items.isNotEmpty() || page.nextCursor == null)
    require((anchor == null && before == null) || page.isAnchoredWindow)
    require(cursor != null || anchor == null || page.items.firstOrNull()?.id == anchor)
    require(before == null || page.items.none { it.id == before })
}

private fun CalendarPageQuery.parameters(): Map<String, String> =
    mapOf(
        "scope" to "current",
        "workspaceId" to workspaceId.toString(),
        "fromDate" to fromDate.toString(),
        "toDate" to toDate.toString(),
        "timeZoneId" to zoneId.id,
    )
