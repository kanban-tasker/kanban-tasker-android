package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.CalendarPageRepository
import com.johnsontech.kanbantasker.core.model.CalendarPageQuery
import com.johnsontech.kanbantasker.core.model.CalendarPageRead
import com.johnsontech.kanbantasker.core.model.CalendarTaskPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.LocalDate

/** Refill a retained day with at most six protected pages, never all pages or cursor history. */
internal class CalendarWindowReader(
    private val repository: CalendarPageRepository,
) {
    suspend fun boundary(
        content: CalendarPagedContent,
        preceding: Boolean,
        expected: CollectionOwner,
    ) = repository.next(
        CalendarTaskPageQuery(
            content.query,
            content.date,
            content.summary.collectionVersion,
            anchorTaskId =
                content.page.items
                    .lastOrNull()
                    ?.id
                    .takeUnless { preceding },
            beforeTaskId =
                content.page.items
                    .firstOrNull()
                    ?.id
                    .takeIf { preceding },
        ),
        expectedOwner = expected,
    )

    suspend fun read(
        query: CalendarPageQuery,
        date: LocalDate,
        owner: CollectionOwner,
        anchor: Int?,
        size: Int,
    ): Outcome<CalendarPageRead> {
        val result = repository.read(query, date, anchor, owner)
        if (result !is Outcome.Success || result.value !is CalendarPageRead.Paged) return result
        var view = result.value as CalendarPageRead.Paged
        val seen = mutableSetOf<String>()
        repeat(MAX_REFRESH_PAGES - 1) {
            currentCoroutineContext().ensureActive()
            val cursor = view.tasks.nextCursor
            if (cursor == null || view.tasks.items.size >= size) return Outcome.Success(view)
            val next =
                append(view, seen) {
                    repository.next(
                        CalendarTaskPageQuery(query, date, view.summary.collectionVersion, cursor, anchorTaskId = anchor),
                        owner,
                    )
                }
            if (next is Outcome.Failure) return next
            view = (next as Outcome.Success).value
        }
        return Outcome.Success(view)
    }

    private suspend fun append(
        view: CalendarPageRead.Paged,
        seen: MutableSet<String>,
        fetch: suspend () -> Outcome<CollectionPage<KanbanTask>>,
    ): Outcome<CalendarPageRead.Paged> {
        val cursor = view.tasks.nextCursor
        if (cursor == null || !seen.add(cursor)) return Outcome.Failure(calendarChanged())
        val next = fetch()
        if (next is Outcome.Failure) return next
        val page = (next as Outcome.Success).value
        val rows = (view.tasks.items + page.items).distinctBy { row -> row.id }
        return if (page.collectionVersion != view.summary.collectionVersion || rows.size > CalendarWindowRetention.LIMIT) {
            Outcome.Failure(calendarChanged())
        } else {
            Outcome.Success(view.copy(tasks = page.copy(items = rows, totalCount = view.tasks.totalCount)))
        }
    }

    private companion object {
        const val MAX_REFRESH_PAGES = 6
    }
}
