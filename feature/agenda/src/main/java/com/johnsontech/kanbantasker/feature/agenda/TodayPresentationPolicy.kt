package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowWidthClass

object TodayPresentationPolicy {
    fun present(
        agenda: TodayAgenda?,
        focus: TodayFocus,
        expandedSections: Set<TodaySectionKind> = emptySet(),
        fallbackWorkspaceId: Int? = null,
    ): TodayPresentation {
        val value = agenda ?: TodayAgenda()
        return TodayPresentation(
            metrics = metrics(value, fallbackWorkspaceId),
            sections = sections(value, focus, expandedSections, fallbackWorkspaceId),
        )
    }

    fun metrics(
        agenda: TodayAgenda,
        fallbackWorkspaceId: Int? = null,
    ): TodayMetrics =
        TodayMetrics(
            today = deduplicateTasks(agenda.dueToday, fallbackWorkspaceId).size,
            overdue = deduplicateTasks(agenda.overdue, fallbackWorkspaceId).size,
            highPriority = deduplicateTasks(agenda.highPriority, fallbackWorkspaceId).size,
            upcoming = deduplicateTasks(agenda.upcoming, fallbackWorkspaceId).size,
        )

    fun deduplicateTasks(
        values: Iterable<KanbanTask>,
        fallbackWorkspaceId: Int? = null,
    ): List<KanbanTask> =
        values.distinctBy { task ->
            TodayTaskIdentity(task.workspaceId ?: fallbackWorkspaceId, task.id)
        }

    private fun sections(
        agenda: TodayAgenda,
        focus: TodayFocus,
        expandedSections: Set<TodaySectionKind>,
        fallbackWorkspaceId: Int?,
    ): List<TodaySection> =
        when (focus) {
            TodayFocus.ALL -> allSections(agenda, expandedSections, fallbackWorkspaceId)
            TodayFocus.DUE_TODAY ->
                listOfTaskSection(
                    TodaySectionKind.DUE_TODAY,
                    "Due today",
                    agenda.dueToday,
                    expandedSections,
                    fallbackWorkspaceId,
                )
            TodayFocus.LISTS -> listOfListSection(agenda.listItemsDueToday, expandedSections, fallbackWorkspaceId)
            TodayFocus.ATTENTION ->
                listOfTaskSection(
                    TodaySectionKind.ATTENTION,
                    "Needs attention",
                    agenda.overdue + agenda.highPriority,
                    expandedSections,
                    fallbackWorkspaceId,
                )
            TodayFocus.UPCOMING ->
                listOfTaskSection(
                    TodaySectionKind.UPCOMING,
                    "Upcoming",
                    agenda.upcoming,
                    expandedSections,
                    fallbackWorkspaceId,
                )
            TodayFocus.HIGH ->
                listOfTaskSection(
                    TodaySectionKind.HIGH,
                    "High priority",
                    agenda.highPriority,
                    expandedSections,
                    fallbackWorkspaceId,
                )
        }

    private fun allSections(
        agenda: TodayAgenda,
        expandedSections: Set<TodaySectionKind>,
        fallbackWorkspaceId: Int?,
    ): List<TodaySection> {
        val seen = mutableSetOf<TodayTaskIdentity>()
        val context = SectionContext(expandedSections, fallbackWorkspaceId)
        val sections =
            listOfNotNull(
                uniqueTaskSection(
                    TodaySectionKind.OVERDUE,
                    "Overdue",
                    agenda.overdue,
                    context,
                    seen,
                ),
                uniqueTaskSection(
                    TodaySectionKind.DUE_TODAY,
                    "Due today",
                    agenda.dueToday,
                    context,
                    seen,
                ),
                uniqueTaskSection(
                    TodaySectionKind.HIGH,
                    "High priority",
                    agenda.highPriority,
                    context,
                    seen,
                ),
                uniqueTaskSection(
                    TodaySectionKind.UPCOMING,
                    "Upcoming",
                    agenda.upcoming,
                    context,
                    seen,
                ),
            ).toMutableList<TodaySection>()
        listSection(agenda.listItemsDueToday, expandedSections, fallbackWorkspaceId)?.let(sections::add)
        return sections
    }

    private fun uniqueTaskSection(
        kind: TodaySectionKind,
        title: String,
        values: List<KanbanTask>,
        context: SectionContext,
        seen: MutableSet<TodayTaskIdentity>,
    ): TodaySection.Tasks? {
        val unique =
            deduplicateTasks(values, context.fallbackWorkspaceId).filter { task ->
                seen.add(TodayTaskIdentity(task.workspaceId ?: context.fallbackWorkspaceId, task.id))
            }
        return taskSection(kind, title, unique, context.expandedSections)
    }

    private fun listOfTaskSection(
        kind: TodaySectionKind,
        title: String,
        values: List<KanbanTask>,
        expandedSections: Set<TodaySectionKind>,
        fallbackWorkspaceId: Int?,
    ): List<TodaySection> =
        listOfNotNull(
            taskSection(kind, title, deduplicateTasks(values, fallbackWorkspaceId), expandedSections),
        )

    private fun taskSection(
        kind: TodaySectionKind,
        title: String,
        values: List<KanbanTask>,
        expandedSections: Set<TodaySectionKind>,
    ): TodaySection.Tasks? {
        if (values.isEmpty()) return null
        val expanded = kind in expandedSections
        return TodaySection.Tasks(
            kind = kind,
            title = title,
            values = values.visible(expanded),
            totalCount = values.size,
            expanded = expanded,
        )
    }

    private fun listOfListSection(
        values: List<TaskListItem>,
        expandedSections: Set<TodaySectionKind>,
        fallbackWorkspaceId: Int?,
    ): List<TodaySection> = listOfNotNull(listSection(values, expandedSections, fallbackWorkspaceId))

    private fun listSection(
        values: List<TaskListItem>,
        expandedSections: Set<TodaySectionKind>,
        fallbackWorkspaceId: Int?,
    ): TodaySection.ListItems? {
        val unique = values.distinctBy { (it.workspaceId ?: fallbackWorkspaceId) to it.id }
        if (unique.isEmpty()) return null
        val expanded = TodaySectionKind.LISTS in expandedSections
        return TodaySection.ListItems(
            values = unique.visible(expanded),
            totalCount = unique.size,
            expanded = expanded,
        )
    }

    private fun <T> List<T>.visible(expanded: Boolean): List<T> = if (expanded) this else take(SECTION_PREVIEW_LIMIT)

    private data class SectionContext(
        val expandedSections: Set<TodaySectionKind>,
        val fallbackWorkspaceId: Int?,
    )
}

internal object TodayLayoutPolicy {
    fun metricColumns(widthClass: AdaptiveWindowWidthClass): Int = if (widthClass == AdaptiveWindowWidthClass.EXPANDED) 4 else 2
}

internal const val SECTION_PREVIEW_LIMIT = 8
