package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ScheduleDaysQuery
import com.johnsontech.kanbantasker.core.model.ScheduleDaysSummary
import com.johnsontech.kanbantasker.core.model.ScheduleFacet
import com.johnsontech.kanbantasker.core.model.ScheduleFacetKind
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.SchedulePageQuery
import com.johnsontech.kanbantasker.core.model.SchedulePageRead
import com.johnsontech.kanbantasker.core.model.SchedulePreparation
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.SchedulePageResponse
import com.johnsontech.kanbantasker.core.network.SchedulePreparationWire
import com.johnsontech.kanbantasker.core.network.decodeSchedulePage
import java.time.LocalDate
import java.util.UUID

internal class SchedulePageReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun read(
        query: SchedulePageQuery,
        projectionId: String?,
        cursor: String?,
        ensureCurrent: () -> Unit = {},
    ): SchedulePageRead {
        val supported = capabilities.supports("schedule", "schedule-facets", "schedule-days")
        ensureCurrent()
        check(supported) { "Schedule paging is not available on this server." }
        val parameters = query.parameters().toMutableMap()
        projectionId?.let { parameters["projectionId"] = validatedProjectionId(it) }
        cursor?.let { parameters["cursor"] = it }
        val response = api.schedulePage(parameters).decodeSchedulePage()
        ensureCurrent()
        return decode(response, projectionId, cursor)
    }

    suspend fun status(projectionId: String): SchedulePreparation {
        val value = api.scheduleProjection(validatedProjectionId(projectionId)).toDomain()
        require(value.projectionId == projectionId)
        return value
    }

    suspend fun days(
        projectionId: String,
        query: ScheduleDaysQuery,
    ): ScheduleDaysSummary {
        val summary = api.scheduleDays(validatedProjectionId(projectionId), query.parameters())
        require(summary.projectionId == projectionId && summary.collectionVersion.isNotBlank())
        require(summary.days.size <= 366)
        val counts = summary.days.associate { LocalDate.parse(it.date) to it.totalCount }
        require(counts.size == summary.days.size && counts.values.all { it >= 0 })
        require(counts.keys.all { it >= query.fromDate && it < query.toDate })
        require(
            counts.size.toLong() ==
                java.time.temporal.ChronoUnit.DAYS
                    .between(query.fromDate, query.toDate),
        )
        return ScheduleDaysSummary(projectionId, counts, summary.collectionVersion)
    }

    suspend fun dayPage(
        projectionId: String,
        query: ScheduleDaysQuery,
        date: LocalDate,
        cursor: String?,
    ): CollectionPage<ScheduleOccurrence> {
        val parameters = query.parameters().toMutableMap()
        parameters["pageSize"] = "50"
        cursor?.let { parameters["cursor"] = it }
        val page = api.scheduleDayPage(validatedProjectionId(projectionId), date.toString(), parameters)
        require(page.projectionId == projectionId && page.collectionVersion.isNotBlank())
        require(page.items.size <= 50 && (cursor != null || page.totalCount != null))
        require(page.nextCursor == null || page.nextCursor != cursor)
        val display = TagDisplayMapper(page.tagDisplay)
        return CollectionPage(
            page.items.map { it.toDomain().copy(tagDisplay = display.resolve(it.workspaceId, it.tags)) },
            page.nextCursor,
            page.collectionVersion,
            page.totalCount,
        )
    }

    suspend fun facets(
        projectionId: String,
        kind: ScheduleFacetKind,
        query: String,
        cursor: String?,
    ): CollectionPage<ScheduleFacet> {
        val parameters = mutableMapOf("pageSize" to "50", "query" to query)
        cursor?.let { parameters["cursor"] = it }
        val page = api.scheduleFacets(validatedProjectionId(projectionId), kind.wireValue, parameters)
        require(page.items.size <= 50 && page.collectionVersion.isNotBlank())
        require(cursor != null || page.totalCount != null)
        require(page.nextCursor == null || page.nextCursor != cursor)
        return CollectionPage(
            page.items.map { ScheduleFacet(it.value, it.boardId, it.workspaceId) },
            page.nextCursor,
            page.collectionVersion,
            page.totalCount,
        )
    }

    private fun decode(
        response: SchedulePageResponse,
        projectionId: String?,
        cursor: String?,
    ): SchedulePageRead =
        when (response) {
            is SchedulePageResponse.Preparing -> {
                val state = response.value.toDomain()
                require(state.status == "queued" || state.status == "processing")
                require(projectionId == null || state.projectionId == projectionId)
                SchedulePageRead.Preparing(state, response.retryAfterMillis)
            }
            is SchedulePageResponse.Ready -> {
                val page = response.page
                require(!page.isAnchoredWindow)
                val identity = validatedProjectionId(requireNotNull(page.projectionId))
                require(projectionId == null || projectionId == identity)
                require(page.items.size <= 50 && page.collectionVersion.isNotBlank())
                require(cursor != null || page.totalCount != null)
                require(page.nextCursor == null || page.nextCursor != cursor)
                val display = TagDisplayMapper(page.tagDisplay)
                SchedulePageRead.Ready(
                    identity,
                    CollectionPage(
                        page.items.map { it.toDomain().copy(tagDisplay = display.resolve(it.workspaceId, it.tags)) },
                        page.nextCursor,
                        page.collectionVersion,
                        page.totalCount,
                    ),
                )
            }
        }
}

private fun SchedulePageQuery.parameters(): Map<String, String> =
    buildMap {
        put("scope", agenda.scope.name.lowercase())
        put("from", from.toString())
        put("to", to.toString())
        put("timeZoneId", zoneId.id)
        put("pageSize", "50")
        put("displayMode", agenda.displayMode.wireValue)
        put("includeArchived", agenda.includeArchived.toString())
        put("excludeCompleted", agenda.excludeCompleted.toString())
        agenda.workspaceId?.let { put("workspaceId", it.toString()) }
        agenda.boardId?.let { put("boardId", it.toString()) }
        agenda.query?.let { put("query", it) }
        agenda.priority?.let { put("priority", it) }
        agenda.columnName?.let { put("columnName", it) }
        agenda.tag?.let { put("tag", it) }
    }

private fun SchedulePreparationWire.toDomain(): SchedulePreparation {
    validatedProjectionId(projectionId)
    require(status in setOf("queued", "processing", "ready", "failed"))
    require(processedTaskCount >= 0 && occurrenceCount >= 0)
    return SchedulePreparation(projectionId, status, processedTaskCount, occurrenceCount, code)
}

private fun validatedProjectionId(value: String): String {
    require(UUID.fromString(value).toString() == value.lowercase())
    return value
}

private fun ScheduleDaysQuery.parameters(): Map<String, String> =
    mapOf("fromDate" to fromDate.toString(), "toDate" to toDate.toString(), "timeZoneId" to zoneId.id)
