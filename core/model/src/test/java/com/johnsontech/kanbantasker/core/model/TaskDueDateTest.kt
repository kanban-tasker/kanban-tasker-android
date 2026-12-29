package com.johnsontech.kanbantasker.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class TaskDueDateTest {
    @Test
    fun `all day stays on its calendar date until local day ends including DST`() {
        for (zone in listOf("UTC", "America/New_York", "Asia/Tokyo").map(ZoneId::of)) {
            for (date in listOf("2026-03-08", "2026-09-05", "2026-11-01").map(LocalDate::parse)) {
                val task = task("${date}T00:00:00Z")
                val nextDay = date.plusDays(1).atStartOfDay(zone).toInstant()
                assertTrue(TaskDueDate.isAllDay(task))
                assertEquals(date, TaskDueDate.calendarDate(task, zone))
                assertEquals(nextDay.minusNanos(1), TaskDueDate.deadline(task, zone))
                assertFalse(TaskDueDate.isOverdue(task, date.atTime(12, 0).atZone(zone).toInstant(), zone))
                assertFalse(TaskDueDate.isOverdue(task, nextDay.minusNanos(1), zone))
                assertTrue(TaskDueDate.isOverdue(task, nextDay, zone))
                assertEquals(Instant.parse("${date}T00:00:00Z"), task.dueAt?.value)
            }
        }
    }

    @Test
    fun `midnight with work block remains a timed instant`() {
        val zone = ZoneId.of("America/New_York")
        val due = task("2026-09-05T00:00:00Z")
        for (task in listOf(due.copy(startAt = due.dueAt), due.copy(endAt = due.dueAt))) {
            assertFalse(TaskDueDate.isAllDay(task))
            assertEquals(LocalDate.parse("2026-09-04"), TaskDueDate.calendarDate(task, zone))
            assertEquals(task.dueAt?.value, TaskDueDate.deadline(task, zone))
            assertTrue(TaskDueDate.isOverdue(task, Instant.parse("2026-09-05T01:00:00Z"), zone))
        }
        assertFalse(TaskDueDate.isAllDay(task("2026-09-05T00:00:00.000000001Z")))
    }

    @Test
    fun `missing completed and archived tasks are not overdue`() {
        val zone = ZoneId.of("UTC")
        val task = task("2026-09-05T00:00:00Z")
        val now = Instant.parse("2026-09-06T12:00:00Z")
        assertFalse(TaskDueDate.isAllDay(task.copy(dueAt = null)))
        assertNull(TaskDueDate.deadline(task.copy(dueAt = null), zone))
        for (inactive in listOf(
            task.copy(dueAt = null),
            task.copy(finishedAt = task.dueAt),
            task.copy(isArchived = true),
            task.copy(archivedAt = task.dueAt),
        )) {
            assertFalse(TaskDueDate.isOverdue(inactive, now, zone))
        }
    }

    private fun task(due: String) =
        KanbanTask(id = 1, boardId = 1, title = "Date fixture", category = "Doing", dueAt = InstantValue(Instant.parse(due)))
}
