package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowWidthClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayPresentationPolicyTest {
    @Test
    fun `metrics deduplicate by workspace and task id`() {
        val first = task(id = 4, workspaceId = 1, title = "First")
        val duplicate = first.copy(title = "Duplicate response entry")
        val sameIdElsewhere = first.copy(workspaceId = 2, title = "Other workspace")

        val metrics =
            TodayPresentationPolicy.metrics(
                TodayAgenda(dueToday = listOf(first, duplicate, sameIdElsewhere)),
            )

        assertEquals(2, metrics.today)
    }

    @Test
    fun `all focus shows a task only in its first authoritative section`() {
        val repeated = task(id = 1, workspaceId = 3, title = "Repeated")
        val upcoming = task(id = 2, workspaceId = 3, title = "Upcoming")
        val agenda =
            TodayAgenda(
                overdue = listOf(repeated),
                dueToday = listOf(repeated),
                highPriority = listOf(repeated),
                upcoming = listOf(repeated, upcoming),
            )

        val presentation = TodayPresentationPolicy.present(agenda, TodayFocus.ALL)
        val tasks = presentation.sections.filterIsInstance<TodaySection.Tasks>().flatMap(TodaySection.Tasks::values)

        assertEquals(listOf("Repeated", "Upcoming"), tasks.map(KanbanTask::title))
        assertEquals(listOf(TodaySectionKind.OVERDUE, TodaySectionKind.UPCOMING), presentation.sections.map { it.kind })
    }

    @Test
    fun `attention combines overdue then high priority without duplicates`() {
        val overdue = task(id = 1, workspaceId = 1, title = "Overdue")
        val high = task(id = 2, workspaceId = 1, title = "High")
        val agenda = TodayAgenda(overdue = listOf(overdue), highPriority = listOf(overdue, high))

        val section =
            TodayPresentationPolicy
                .present(agenda, TodayFocus.ATTENTION)
                .sections
                .single() as TodaySection.Tasks

        assertEquals(listOf("Overdue", "High"), section.values.map(KanbanTask::title))
    }

    @Test
    fun `sections preview eight results until expanded`() {
        val values = (1..10).map { task(id = it, workspaceId = 1, title = "Task $it") }
        val agenda = TodayAgenda(upcoming = values)

        val preview = TodayPresentationPolicy.present(agenda, TodayFocus.UPCOMING).sections.single()
        val expanded =
            TodayPresentationPolicy
                .present(
                    agenda,
                    TodayFocus.UPCOMING,
                    expandedSections = setOf(TodaySectionKind.UPCOMING),
                ).sections
                .single()

        assertEquals(SECTION_PREVIEW_LIMIT, (preview as TodaySection.Tasks).values.size)
        assertEquals(10, (expanded as TodaySection.Tasks).values.size)
        assertTrue(expanded.expanded)
    }

    @Test
    fun `list focus deduplicates list items per workspace`() {
        val item = TaskListItem(id = 5, listId = 10, title = "Call", workspaceId = 1)
        val agenda = TodayAgenda(listItemsDueToday = listOf(item, item, item.copy(workspaceId = 2)))

        val section = TodayPresentationPolicy.present(agenda, TodayFocus.LISTS).sections.single()

        assertEquals(2, section.totalCount)
    }

    @Test
    fun `metric layout uses one row only for expanded width`() {
        assertEquals(2, TodayLayoutPolicy.metricColumns(AdaptiveWindowWidthClass.COMPACT))
        assertEquals(2, TodayLayoutPolicy.metricColumns(AdaptiveWindowWidthClass.MEDIUM))
        assertEquals(4, TodayLayoutPolicy.metricColumns(AdaptiveWindowWidthClass.EXPANDED))
    }

    private fun task(
        id: Int,
        workspaceId: Int,
        title: String,
    ) = KanbanTask(
        id = id,
        boardId = 20,
        title = title,
        category = "To Do",
        workspaceId = workspaceId,
    )
}
