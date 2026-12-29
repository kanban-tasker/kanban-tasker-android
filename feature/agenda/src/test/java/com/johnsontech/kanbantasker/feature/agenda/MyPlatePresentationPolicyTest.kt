package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowWidthClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class MyPlatePresentationPolicyTest {
    @Test
    fun `all day grouping and overdue count agree through local day end`() {
        val date = LocalDate.parse("2026-09-05")
        val agenda = MyPlateAgenda(tasks = listOf(task(1, "All day", "None", TaskFixture(dueAt = "2026-09-05T00:00:00Z"))))
        for (zone in listOf("UTC", "America/New_York", "Asia/Tokyo").map(ZoneId::of)) {
            for ((daysLater, group) in listOf(0L to "Today", 1L to "Overdue")) {
                val result =
                    MyPlatePresentationPolicy.present(
                        MyPlatePresentationRequest(
                            agenda = agenda,
                            query = "",
                            filters = MyPlateFilters(),
                            grouping = MyPlateGrouping.DUE,
                            context =
                                MyPlatePresentationContext(
                                    now =
                                        date
                                            .plusDays(daysLater)
                                            .atTime(12, 0)
                                            .atZone(zone)
                                            .toInstant(),
                                    zoneId = zone,
                                ),
                        ),
                    )
                assertEquals(group, result.groups.single().title)
                assertEquals(daysLater.toInt(), result.metrics.overdue)
            }
        }
    }

    @Test
    fun `projection deduplicates by workspace and task before applying local filters`() {
        val first = task(id = 1, title = "Launch", priority = "High", fixture = TaskFixture(tags = "Mobile"))
        val agenda =
            MyPlateAgenda(
                tasks =
                    listOf(
                        first,
                        first.copy(title = "Duplicate response"),
                        task(
                            id = 1,
                            title = "Launch web",
                            priority = "Low",
                            fixture = TaskFixture(workspaceId = 20, boardId = 200),
                        ),
                        task(
                            id = 2,
                            title = "Archived",
                            priority = "High",
                            fixture = TaskFixture(archived = true),
                        ),
                    ),
                boards =
                    listOf(
                        Board(100, 10, "Workspace 10", "Mobile"),
                        Board(200, 20, "Workspace 20", "Web"),
                    ),
            )

        val presentation =
            MyPlatePresentationPolicy.present(
                MyPlatePresentationRequest(
                    agenda = agenda,
                    query = "mobile",
                    filters =
                        MyPlateFilters(
                            board = MyPlateBoardIdentity(10, 100),
                            priority = MyPlatePriorityFilter.HIGH,
                        ),
                    grouping = MyPlateGrouping.BOARD,
                    context =
                        MyPlatePresentationContext(
                            now = NOW,
                            zoneId = ZoneOffset.UTC,
                        ),
                ),
            )

        assertEquals(3, presentation.totalCount)
        assertEquals(1, presentation.visibleCount)
        val task =
            presentation.groups
                .single()
                .tasks
                .single()
        assertEquals("Launch", task.task.title)
        assertEquals(MyPlateTaskIdentity(10, 1), task.identity)
        assertEquals(MyPlateTaskTarget(10, 100, 1), task.target)
    }

    @Test
    fun `metrics describe open overdue and high tasks in the visible projection`() {
        val agenda =
            MyPlateAgenda(
                tasks =
                    listOf(
                        task(
                            1,
                            "Overdue high",
                            "High",
                            TaskFixture(dueAt = "2026-08-02T12:00:00Z"),
                        ),
                        task(2, "Open low", "Low", TaskFixture(dueAt = "2026-08-05T12:00:00Z")),
                        task(
                            3,
                            "Finished high",
                            "High",
                            TaskFixture(finishedAt = "2026-08-01T12:00:00Z"),
                        ),
                        task(4, "Open critical", "Critical"),
                    ),
            )

        val presentation =
            MyPlatePresentationPolicy.present(
                MyPlatePresentationRequest(
                    agenda = agenda,
                    query = "",
                    filters = MyPlateFilters(),
                    grouping = MyPlateGrouping.PRIORITY,
                    context = MyPlatePresentationContext(now = NOW, zoneId = ZoneOffset.UTC),
                ),
            )

        assertEquals(MyPlateMetrics(open = 3, overdue = 1, high = 2), presentation.metrics)
    }

    @Test
    fun `priority supports low and none and archive remains an explicit filter`() {
        val agenda =
            MyPlateAgenda(
                tasks =
                    listOf(
                        task(1, "Low", "Low"),
                        task(2, "None", "None"),
                        task(3, "Archived none", "None", TaskFixture(archived = true)),
                    ),
            )

        val low = present(agenda, MyPlateFilters(priority = MyPlatePriorityFilter.LOW))
        val none = present(agenda, MyPlateFilters(priority = MyPlatePriorityFilter.NONE))
        val archivedNone =
            present(
                agenda,
                MyPlateFilters(priority = MyPlatePriorityFilter.NONE, includeArchived = true),
            )

        assertEquals(listOf("Low"), low.groups.flatMap(MyPlateTaskGroup::tasks).map { it.task.title })
        assertEquals(listOf("None"), none.groups.flatMap(MyPlateTaskGroup::tasks).map { it.task.title })
        assertEquals(2, archivedNone.visibleCount)
    }

    @Test
    fun `critical is independently filterable ahead of high`() {
        val agenda =
            MyPlateAgenda(
                tasks = listOf(task(1, "Critical", "Critical"), task(2, "High", "High")),
            )

        val critical = present(agenda, MyPlateFilters(priority = MyPlatePriorityFilter.CRITICAL))

        assertEquals(listOf("Critical"), critical.groups.flatMap(MyPlateTaskGroup::tasks).map { it.task.title })
        assertTrue(MyPlatePriorityFilter.CRITICAL.ordinal < MyPlatePriorityFilter.HIGH.ordinal)
    }

    @Test
    fun `due grouping uses product order and caps each collapsed section at eight`() {
        val tasks =
            (1..10).map { id ->
                task(id, "Today $id", "None", TaskFixture(dueAt = "2026-08-03T18:00:00Z"))
            } +
                task(20, "Overdue", "None", TaskFixture(dueAt = "2026-08-02T12:00:00Z")) +
                task(21, "Unscheduled", "None")
        val agenda = MyPlateAgenda(tasks = tasks)

        val collapsed = present(agenda, MyPlateFilters())
        val today = collapsed.groups.first { it.title == "Today" }
        val expanded =
            MyPlatePresentationPolicy.present(
                MyPlatePresentationRequest(
                    agenda = agenda,
                    query = "",
                    filters = MyPlateFilters(),
                    grouping = MyPlateGrouping.DUE,
                    expandedGroups = setOf(today.identity),
                    context = MyPlatePresentationContext(now = NOW, zoneId = ZoneOffset.UTC),
                ),
            )

        assertEquals(listOf("Overdue", "Today", "Unscheduled"), collapsed.groups.map(MyPlateTaskGroup::title))
        assertEquals(8, today.tasks.size)
        assertFalse(today.expanded)
        val expandedToday = expanded.groups.first { it.title == "Today" }
        assertEquals(10, expandedToday.tasks.size)
        assertTrue(expandedToday.expanded)
    }

    @Test
    fun `grouping control is compact on phones and inline at larger widths`() {
        assertFalse(MyPlateLayoutPolicy.showsInlineGrouping(AdaptiveWindowWidthClass.COMPACT))
        assertTrue(MyPlateLayoutPolicy.showsInlineGrouping(AdaptiveWindowWidthClass.MEDIUM))
        assertTrue(MyPlateLayoutPolicy.showsInlineGrouping(AdaptiveWindowWidthClass.EXPANDED))
    }

    private fun present(
        agenda: MyPlateAgenda,
        filters: MyPlateFilters,
    ) = MyPlatePresentationPolicy.present(
        MyPlatePresentationRequest(
            agenda = agenda,
            query = "",
            filters = filters,
            grouping = MyPlateGrouping.DUE,
            context = MyPlatePresentationContext(now = NOW, zoneId = ZoneOffset.UTC),
        ),
    )

    private fun task(
        id: Int,
        title: String,
        priority: String,
        fixture: TaskFixture = TaskFixture(),
    ) = KanbanTask(
        id = id,
        workspaceId = fixture.workspaceId,
        workspaceName = "Workspace ${fixture.workspaceId}",
        boardId = fixture.boardId,
        boardName = "Board ${fixture.boardId}",
        title = title,
        category = "Open",
        columnName = "Open",
        priority = priority,
        tags = fixture.tags,
        dueAt = fixture.dueAt?.let { InstantValue(Instant.parse(it)) },
        finishedAt = fixture.finishedAt?.let { InstantValue(Instant.parse(it)) },
        isArchived = fixture.archived,
    )

    private data class TaskFixture(
        val workspaceId: Int = 10,
        val boardId: Int = 100,
        val tags: String? = null,
        val dueAt: String? = null,
        val finishedAt: String? = null,
        val archived: Boolean = false,
    )

    private companion object {
        val NOW: Instant = Instant.parse("2026-08-03T12:00:00Z")
    }
}
