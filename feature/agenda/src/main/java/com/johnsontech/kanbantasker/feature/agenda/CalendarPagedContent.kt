package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.CalendarPageQuery
import com.johnsontech.kanbantasker.core.model.CalendarPageSummary
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import java.time.LocalDate

data class CalendarPagedContent(
    val query: CalendarPageQuery,
    val summary: CalendarPageSummary,
    val date: LocalDate,
    val page: CollectionPage<KanbanTask>,
    val loading: Boolean = false,
    val invalidated: Boolean = false,
    val hasEarlier: Boolean = false,
    val hasMore: Boolean = page.nextCursor != null,
    val visibleTaskId: Int? = null,
    val visibleOffset: Int = 0,
) {
    fun accept(
        next: CollectionPage<KanbanTask>,
        preceding: Boolean,
    ): CalendarPagedContent? {
        val merged = (if (preceding) next.items + page.items else page.items + next.items).distinctBy { it.id }
        val retained = CalendarWindowRetention.retain(merged, visibleTaskId, preceding) ?: return null
        val droppedHead = retained.firstOrNull()?.id != merged.firstOrNull()?.id
        val droppedTail = retained.lastOrNull()?.id != merged.lastOrNull()?.id
        return copy(
            page = next.copy(items = retained, totalCount = page.totalCount),
            hasEarlier = if (preceding) next.nextCursor != null || droppedHead else hasEarlier || droppedHead,
            hasMore = if (preceding) hasMore || droppedTail else next.nextCursor != null || droppedTail,
            loading = false,
        )
    }
}
