package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TaskDueDatePolicyTest {
    @Test
    fun `all day date is UTC midnight and survives zones and DST boundaries`() {
        val date = LocalDate.of(2026, 11, 1)
        val value = TaskDueDatePolicy.allDayInstant(date)

        assertEquals(Instant.parse("2026-11-01T00:00:00Z"), value.value)
        assertEquals(date, TaskDueDatePolicy.allDayDate(value))
        assertEquals(date, TaskDueDatePolicy.allDayDate(TaskDueDatePolicy.allDayInstant(date)))
    }

    @Test
    fun `only UTC midnight due without work block is inferred as all day`() {
        val midnight = InstantValue(Instant.parse("2026-08-03T00:00:00Z"))
        assertTrue(TaskDueDatePolicy.isAllDay(KanbanTask(1, 2, "Date only", category = "Open", dueAt = midnight)))
        assertFalse(
            TaskDueDatePolicy.isAllDay(
                KanbanTask(1, 2, "Work", category = "Open", dueAt = midnight, startAt = midnight),
            ),
        )
        assertFalse(
            TaskDueDatePolicy.isAllDay(
                KanbanTask(
                    1,
                    2,
                    "Timed midnight",
                    category = "Open",
                    dueAt =
                        TaskDueDatePolicy.timedInstant(
                            LocalDate.of(2026, 8, 3),
                            LocalTime.MIDNIGHT,
                            ZoneId.of("America/New_York"),
                        ),
                ),
            ),
        )
    }
}
