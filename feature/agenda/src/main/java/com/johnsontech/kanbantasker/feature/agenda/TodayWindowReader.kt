package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TodayPageRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayTaskPageQuery
import com.johnsontech.kanbantasker.core.model.TodayTaskPageSection
import com.johnsontech.kanbantasker.core.model.TodayWindowAnchors
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One paired summary, then at most six pages per retained stream. No all-page cursor history. */
internal class TodayWindowReader(
    private val repository: TodayPageRepository,
) {
    suspend fun boundary(
        content: TodayPagedContent,
        section: TodayTaskPageSection,
        preceding: Boolean,
        owner: CollectionOwner,
    ) = repository.next(
        TodayTaskPageQuery(
            content.query,
            section,
            anchorTaskId =
                content
                    .page(section)
                    .items
                    .lastOrNull()
                    ?.id
                    .takeUnless { preceding },
            beforeTaskId =
                content
                    .page(section)
                    .items
                    .firstOrNull()
                    ?.id
                    .takeIf { preceding },
        ),
        owner,
    )

    suspend fun read(
        query: TodayPageQuery,
        owner: CollectionOwner,
        previous: TodayPagedContent?,
        onThrottleMillis: (Long) -> Unit = {},
    ): Outcome<TodayPageRead> {
        val anchors = TodayWindowAnchors(previous?.anchor(TodayTaskPageSection.DUE), previous?.anchor(TodayTaskPageSection.OVERDUE))
        val result = repository.read(query, anchors, owner, onThrottleMillis)
        if (result !is Outcome.Success || result.value !is TodayPageRead.Paged) return result
        var view = result.value as TodayPageRead.Paged
        for (section in TodayTaskPageSection.entries) {
            val size =
                previous
                    ?.page(section)
                    ?.items
                    ?.size
                    ?.coerceAtLeast(50) ?: view.page(section).items.size
            val request = TodayTaskPageQuery(query, section, anchorTaskId = anchors.forSection(section))
            val refilled = refill(owner, view, request, size)
            if (refilled is Outcome.Failure) return refilled
            view = (refilled as Outcome.Success).value
        }
        return Outcome.Success(view)
    }

    private suspend fun refill(
        owner: CollectionOwner,
        initial: TodayPageRead.Paged,
        request: TodayTaskPageQuery,
        size: Int,
    ): Outcome<TodayPageRead.Paged> {
        var view = initial
        val seen = mutableSetOf<String>()
        repeat(5) {
            currentCoroutineContext().ensureActive()
            val page = view.page(request.section)
            val cursor = page.nextCursor
            if (cursor == null || page.items.size >= size) return Outcome.Success(view)
            if (!seen.add(cursor)) return Outcome.Failure(todayChanged())
            val result = append(view, request.section) { repository.next(request.copy(cursor = cursor), owner) }
            if (result is Outcome.Failure) return result
            view = (result as Outcome.Success).value
        }
        return Outcome.Success(view)
    }

    private suspend fun append(
        view: TodayPageRead.Paged,
        section: TodayTaskPageSection,
        fetch: suspend () -> Outcome<CollectionPage<KanbanTask>>,
    ): Outcome<TodayPageRead.Paged> {
        val result = fetch()
        if (result is Outcome.Failure) return result
        val next = (result as Outcome.Success).value
        val page = view.page(section)
        val rows = (page.items + next.items).distinctBy { it.id }
        return if (next.collectionVersion != view.summary.collectionVersion || rows.size > CalendarWindowRetention.LIMIT) {
            Outcome.Failure(todayChanged())
        } else {
            Outcome.Success(view.withPage(section, next.copy(items = rows, totalCount = page.totalCount)))
        }
    }
}

internal fun TodayPageRead.Paged.page(section: TodayTaskPageSection): CollectionPage<KanbanTask> =
    if (section == TodayTaskPageSection.DUE) due else overdue

internal fun TodayPageRead.Paged.withPage(
    section: TodayTaskPageSection,
    page: CollectionPage<KanbanTask>,
): TodayPageRead.Paged = if (section == TodayTaskPageSection.DUE) copy(due = page) else copy(overdue = page)
