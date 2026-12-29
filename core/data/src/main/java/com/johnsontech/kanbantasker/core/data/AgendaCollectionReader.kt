package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.CalendarAgenda
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import java.time.Duration
import java.time.ZoneId

// Explicit complete snapshots, not the incremental agenda UI transport.
internal suspend fun KanbanApiService.readCompleteToday(
    query: AgendaQuery,
    ensureCurrent: () -> Unit,
    zoneId: ZoneId = ZoneId.systemDefault(),
): TodayAgenda {
    val date = requireNotNull(query.date) { "A complete Today read requires a stable local date." }
    val parameters =
        query.agendaParameters() + (
            "date" to
                date.value
                    .atZone(zoneId)
                    .toOffsetDateTime()
                    .toString()
        )
    ensureCurrent()
    val summary = todaySummary(parameters)
    ensureCurrent()
    require(summary.collectionVersion.isNotBlank() && summary.dueTodayCount >= 0 && summary.overdueCount >= 0)
    require(listOf(summary.upcoming.size, summary.highPriority.size, summary.listItemsDueToday.size).all { it <= 8 })
    val due =
        readCompleteAgendaRows(parameters, ensureCurrent, {
            it.id
        }, AgendaCollectionExpectation(summary.collectionVersion, summary.dueTodayCount)) {
            agendaTasksPage("today-due", it)
        }
    val overdue =
        readCompleteAgendaRows(
            parameters,
            ensureCurrent,
            { it.id },
            AgendaCollectionExpectation(summary.collectionVersion, summary.overdueCount),
        ) {
            agendaTasksPage("today-overdue", it)
        }
    return TodayAgenda(due, overdue, summary.upcoming, summary.highPriority, summary.listItemsDueToday)
}

internal suspend fun KanbanApiService.readCompleteCalendar(
    query: AgendaQuery,
    ensureCurrent: () -> Unit,
): CalendarAgenda {
    val from = requireNotNull(query.from) { "A complete Calendar read requires an explicit date range." }
    val to = requireNotNull(query.to) { "A complete Calendar read requires an explicit date range." }
    require(from.value < to.value && Duration.between(from.value, to.value) <= Duration.ofDays(366))
    val parameters = query.agendaParameters() + mapOf("from" to from.toString(), "to" to to.toString())
    val tasks = readCompleteAgendaRows(parameters, ensureCurrent, { it.id }) { agendaTasksPage("calendar", it) }
    return CalendarAgenda(tasks)
}

internal suspend fun KanbanApiService.readCompleteMyPlate(
    query: AgendaQuery,
    ensureCurrent: () -> Unit,
): MyPlateAgenda {
    val tasks = readCompleteAgendaRows(query.agendaParameters(), ensureCurrent, { it.id }) { agendaTasksPage("my-plate", it) }
    val boardParameters = query.copy(boardId = null, query = null, priority = null, includeArchived = false).agendaParameters()
    val choices =
        readCompleteAgendaRows(boardParameters, ensureCurrent, { if (it.workspaceId > 0) it.id else 0 }) {
            agendaBoardsPage(it)
        }
    val boards =
        choices.map { choice ->
            ensureCurrent()
            val full = boardMetadata(choice.workspaceId, choice.id)
            ensureCurrent()
            require(full.id == choice.id && full.workspaceId == choice.workspaceId && full.name == choice.name && full.notes != null)
            full.copy(workspaceName = choice.workspaceName)
        }
    return MyPlateAgenda(tasks, boards)
}

private fun AgendaQuery.agendaParameters(): Map<String, String> =
    buildMap {
        put("scope", scope.name.lowercase())
        workspaceId?.let { put("workspaceId", it.toString()) }
        boardId?.let { put("boardId", it.toString()) }
        query?.let { put("query", it) }
        priority?.let { put("priority", it) }
        columnName?.let { put("columnName", it) }
        tag?.let { put("tag", it) }
        put("includeArchived", includeArchived.toString())
        put("excludeCompleted", excludeCompleted.toString())
    }

private suspend fun <T> readCompleteAgendaRows(
    parameters: Map<String, String>,
    ensureCurrent: () -> Unit,
    identity: (T) -> Int,
    expected: AgendaCollectionExpectation = AgendaCollectionExpectation(),
    read: suspend (Map<String, String>) -> CollectionPageWire<T>,
): List<T> {
    var total: Int? = null
    val identities = mutableSetOf<Int>()
    val values =
        readCompleteCollection(ensureCurrent) { cursor ->
            val options = parameters + mapOf("pageSize" to "100") + (cursor?.let { mapOf("cursor" to it) } ?: emptyMap())
            val page = read(options)
            require(expected.version == null || page.collectionVersion == expected.version)
            require(page.items.all { identity(it) > 0 && identities.add(identity(it)) })
            if (cursor == null) total = page.totalCount
            require(page.totalCount == null || page.totalCount == total)
            page
        }
    validateCompleteAgendaCount(total, values.size, expected.count)
    return values
}

private data class AgendaCollectionExpectation(
    val version: String? = null,
    val count: Int? = null,
)

private fun validateCompleteAgendaCount(
    total: Int?,
    size: Int,
    expectedCount: Int?,
) {
    val count = requireNotNull(total) { "The complete agenda count is missing." }
    require(count >= 0 && size == count && (expectedCount == null || count == expectedCount))
}
