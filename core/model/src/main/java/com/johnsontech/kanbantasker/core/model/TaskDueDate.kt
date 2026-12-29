package com.johnsontech.kanbantasker.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The existing task contract encodes a date-only due value as UTC midnight without a work block. */
object TaskDueDate {
    fun isAllDay(task: KanbanTask): Boolean = isAllDay(task.startAt?.value, task.endAt?.value, task.dueAt?.value)

    fun isAllDay(task: BoardTaskSummary): Boolean = isAllDay(task.startAt?.value, task.endAt?.value, task.dueAt?.value)

    fun calendarDate(
        task: KanbanTask,
        zoneId: ZoneId,
    ): LocalDate? = calendarDate(task.dueAt?.value, isAllDay(task), zoneId)

    fun calendarDate(
        task: BoardTaskSummary,
        zoneId: ZoneId,
    ): LocalDate? = calendarDate(task.dueAt?.value, isAllDay(task), zoneId)

    fun deadline(
        task: KanbanTask,
        zoneId: ZoneId,
    ): Instant? = deadline(task.dueAt?.value, isAllDay(task), zoneId)

    fun deadline(
        task: BoardTaskSummary,
        zoneId: ZoneId,
    ): Instant? = deadline(task.dueAt?.value, isAllDay(task), zoneId)

    private fun deadline(
        dueAt: Instant?,
        allDay: Boolean,
        zoneId: ZoneId,
    ): Instant? =
        if (allDay) {
            calendarDate(dueAt, true, zoneId)
                ?.plusDays(1)
                ?.atStartOfDay(zoneId)
                ?.toInstant()
                ?.minusNanos(1)
        } else {
            dueAt
        }

    fun isOverdue(
        task: KanbanTask,
        now: Instant,
        zoneId: ZoneId,
    ): Boolean =
        task.finishedAt == null &&
            !task.isArchived &&
            task.archivedAt == null &&
            deadline(task, zoneId)?.isBefore(now) == true

    fun isOverdue(
        task: BoardTaskSummary,
        now: Instant,
        zoneId: ZoneId,
    ): Boolean = task.finishedAt == null && !task.isArchived && deadline(task, zoneId)?.isBefore(now) == true

    private fun isAllDay(
        startAt: Instant?,
        endAt: Instant?,
        dueAt: Instant?,
    ): Boolean = startAt == null && endAt == null && dueAt?.atZone(ZoneOffset.UTC)?.toLocalTime() == LocalTime.MIDNIGHT

    private fun calendarDate(
        dueAt: Instant?,
        allDay: Boolean,
        zoneId: ZoneId,
    ): LocalDate? = dueAt?.atZone(if (allDay) ZoneOffset.UTC else zoneId)?.toLocalDate()
}
