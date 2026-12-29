package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskDueDate
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayTaskPageSection

data class TodayPagedContent(
    val query: TodayPageQuery,
    val read: TodayPageRead.Paged,
    val loading: Set<TodayTaskPageSection> = emptySet(),
    val errors: Map<TodayTaskPageSection, AppError> = emptyMap(),
    val invalidated: Boolean = false,
    val windows: Map<TodayTaskPageSection, TodayWindowPosition> = emptyMap(),
    val readFailure: AppError? = null,
) {
    val agenda: TodayAgenda get() =
        TodayAgenda(
            read.due.items,
            read.overdue.items,
            read.summary.upcoming,
            read.summary.highPriority,
            read.summary.listItemsDueToday,
        )

    fun page(section: TodayTaskPageSection): CollectionPage<KanbanTask> =
        if (section == TodayTaskPageSection.DUE) read.due else read.overdue

    fun position(section: TodayTaskPageSection): TodayWindowPosition =
        windows[section] ?: TodayWindowPosition(hasMore = page(section).nextCursor != null)

    fun anchor(section: TodayTaskPageSection): Int? = position(section).visibleTaskId ?: page(section).items.firstOrNull()?.id

    fun append(
        section: TodayTaskPageSection,
        next: CollectionPage<KanbanTask>,
    ): TodayPagedContent = requireNotNull(accept(section, next, false))

    fun accept(
        section: TodayTaskPageSection,
        next: CollectionPage<KanbanTask>,
        preceding: Boolean,
    ): TodayPagedContent? {
        val previous = page(section)
        val position = position(section)
        val merged = (if (preceding) next.items + previous.items else previous.items + next.items).distinctBy { it.id }
        val retained = CalendarWindowRetention.retain(merged, position.visibleTaskId, preceding) ?: return null
        val droppedHead = retained.firstOrNull()?.id != merged.firstOrNull()?.id
        val droppedTail = retained.lastOrNull()?.id != merged.lastOrNull()?.id
        return copy(
            read = read.withPage(section, next.copy(items = retained, totalCount = previous.totalCount)),
            loading = loading - section,
            errors = errors - section,
            windows =
                windows + (
                    section to
                        position.copy(
                            hasEarlier = if (preceding) next.nextCursor != null || droppedHead else position.hasEarlier || droppedHead,
                            hasMore = if (preceding) position.hasMore || droppedTail else next.nextCursor != null || droppedTail,
                        )
                ),
        )
    }

    fun present(
        focus: TodayFocus,
        expanded: Set<TodaySectionKind>,
    ): TodayPresentation {
        val base = TodayPresentationPolicy.present(agenda, focus, expanded, query.workspaceId)
        val metrics =
            TodayMetrics(
                read.summary.dueTodayCount,
                read.summary.overdueCount,
                read.summary.highPriority.size,
                read.summary.upcoming.size,
            )
        val sections =
            when (focus) {
                TodayFocus.ALL -> allSections(expanded)
                TodayFocus.DUE_TODAY -> listOfNotNull(taskSection(TodaySectionKind.DUE_TODAY, expanded))
                TodayFocus.ATTENTION -> listOfNotNull(taskSection(TodaySectionKind.ATTENTION, expanded))
                else -> base.sections
            }
        return TodayPresentation(metrics, sections)
    }

    private fun allSections(expanded: Set<TodaySectionKind>): List<TodaySection> {
        // Compare against the entire paged window, even when only its first page is loaded.
        val tomorrow = query.dayStart.toLocalDate().plusDays(1)
        val high = read.summary.highPriority.filter { dueDay(it)?.isBefore(tomorrow) != true }
        val highIds =
            read.summary.highPriority
                .map { it.workspaceId to it.id }
                .toSet()
        val upcoming = read.summary.upcoming.filter { (it.workspaceId to it.id) !in highIds }
        val bounded =
            TodayPresentationPolicy.present(
                TodayAgenda(highPriority = high, upcoming = upcoming, listItemsDueToday = read.summary.listItemsDueToday),
                TodayFocus.ALL,
                expanded,
                query.workspaceId,
            )
        return listOfNotNull(
            taskSection(TodaySectionKind.OVERDUE, expanded),
            taskSection(TodaySectionKind.DUE_TODAY, expanded),
        ) + bounded.sections
    }

    // The dashboard API uses the query's fixed offset for timed tasks and the
    // encoded calendar date for all-day tasks, independent of the device's current zone.
    private fun dueDay(task: KanbanTask) = TaskDueDate.calendarDate(task, query.dayStart.offset)

    private fun taskSection(
        kind: TodaySectionKind,
        expanded: Set<TodaySectionKind>,
    ): TodaySection.Tasks? {
        val section = if (kind == TodaySectionKind.DUE_TODAY) TodayTaskPageSection.DUE else TodayTaskPageSection.OVERDUE
        val page = page(section)
        val tail =
            if (kind == TodaySectionKind.ATTENTION) {
                read.summary.highPriority.filter {
                    dueDay(it)?.isBefore(query.dayStart.toLocalDate()) != true
                }
            } else {
                emptyList()
            }
        val total = requireNotNull(page.totalCount) + tail.size
        if (total == 0) return null
        val position = position(section)
        val values = page.items + tail.takeUnless { position.hasMore }.orEmpty()
        val isExpanded = kind in expanded
        return TodaySection.Tasks(
            kind,
            sectionTitle(kind),
            if (isExpanded) values else values.take(SECTION_PREVIEW_LIMIT),
            total,
            isExpanded,
            page.nextCursor,
            section in loading,
            errors[section] ?: readFailure,
            true,
            invalidated,
            position.hasEarlier,
            position.hasMore,
        )
    }
}

data class TodayWindowPosition(
    val hasEarlier: Boolean = false,
    val hasMore: Boolean = false,
    val visibleTaskId: Int? = null,
    val visibleOffset: Int = 0,
)

private fun sectionTitle(kind: TodaySectionKind): String =
    when (kind) {
        TodaySectionKind.DUE_TODAY -> "Due today"
        TodaySectionKind.ATTENTION -> "Needs attention"
        else -> "Overdue"
    }
