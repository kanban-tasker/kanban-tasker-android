package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class CalendarMonthSchedulerTest {
    @Test
    fun `work block ending at UTC midnight stays timed in calendar`() {
        val grouped =
            groupCalendarTasksByDate(
                listOf(task(1, start = "2026-08-03T23:00:00Z", due = "2026-08-04T00:00:00Z")),
                ZoneId.of("America/New_York"),
            )
        assertEquals(listOf(1), grouped.getValue(LocalDate.of(2026, 8, 3)).map(KanbanTask::id))
    }

    @Test
    fun `calendar groups by due date only`() {
        val tasks =
            listOf(
                task(1, start = "2026-08-03T10:00:00Z", due = "2026-08-04T10:00:00Z"),
                task(2, start = "2026-08-04T18:00:00Z"),
            )

        val grouped = groupCalendarTasksByDate(tasks, ZoneId.of("UTC"))

        assertEquals(listOf(1), grouped.getValue(LocalDate.of(2026, 8, 4)).map(KanbanTask::id))
        assertFalse(grouped.values.flatten().any { it.id == 2 })
    }

    @Test
    fun `utc midnight date-only due value does not shift to previous local day`() {
        val grouped =
            groupCalendarTasksByDate(
                listOf(task(1, due = "2026-08-04T00:00:00Z")),
                ZoneId.of("America/New_York"),
            )

        assertEquals(listOf(1), grouped.getValue(LocalDate.of(2026, 8, 4)).map(KanbanTask::id))
    }

    @Test
    fun `calendar deduplicates by qualified task identity`() {
        val duplicate = task(1, due = "2026-08-04T12:00:00Z", workspaceId = 2)
        val sameTaskIdDifferentWorkspace = task(1, due = "2026-08-04T12:00:00Z", workspaceId = 3)

        val grouped = groupCalendarTasksByDate(listOf(duplicate, duplicate, sameTaskIdDifferentWorkspace), ZoneId.of("UTC"))

        assertEquals(2, grouped.getValue(LocalDate.of(2026, 8, 4)).size)
    }

    private fun task(
        id: Int,
        start: String? = null,
        due: String? = null,
        workspaceId: Int? = null,
    ) = KanbanTask(
        id = id,
        boardId = 7,
        workspaceId = workspaceId,
        title = "Task $id",
        category = "Doing",
        startAt = start?.let(Instant::parse)?.let(::InstantValue),
        dueAt = due?.let(Instant::parse)?.let(::InstantValue),
    )
}
