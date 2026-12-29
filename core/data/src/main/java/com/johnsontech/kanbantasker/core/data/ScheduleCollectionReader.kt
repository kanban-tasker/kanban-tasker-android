package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.ScheduleAgenda
import com.johnsontech.kanbantasker.core.model.SchedulePageQuery
import com.johnsontech.kanbantasker.core.model.SchedulePageRead
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import java.time.ZoneId

// Explicit complete snapshots share canonical pages; preparing is never empty success.
internal suspend fun KanbanApiService.readCompleteSchedule(query: AgendaQuery): ScheduleAgenda {
    val from = requireNotNull(query.from) { "A schedule requires an explicit date range." }
    val to = requireNotNull(query.to) { "A schedule requires an explicit date range." }
    require(from.value < to.value)
    val zone = query.timeZoneId?.let(ZoneId::of) ?: ZoneId.systemDefault()
    val options = SchedulePageQuery(query, from.value.atZone(zone).toOffsetDateTime(), to.value.atZone(zone).toOffsetDateTime(), zone)
    val reader = SchedulePageReader(this)
    var projectionId: String? = null
    var totalCount: Int? = null
    val identities = mutableSetOf<String>()
    val values =
        readCompleteCollection({}) { cursor ->
            val result = reader.read(options, projectionId, cursor)
            check(result is SchedulePageRead.Ready) { "The schedule is not ready. Use incremental preparation and status reads." }
            require(projectionId == null || projectionId == result.projectionId)
            if (cursor == null) totalCount = requireNotNull(result.page.totalCount)
            require(result.page.items.all { it.id.isNotBlank() && identities.add(it.id) })
            projectionId = result.projectionId
            CollectionPageWire(result.page.items, result.page.nextCursor, result.page.collectionVersion, result.page.totalCount)
        }
    require(totalCount != null && values.size == totalCount) { "The complete schedule count is inconsistent." }
    return ScheduleAgenda(from, to, values)
}
