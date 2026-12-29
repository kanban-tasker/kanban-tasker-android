package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskDueDate
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

internal object TaskDueDatePolicy {
    fun isAllDay(task: KanbanTask): Boolean = TaskDueDate.isAllDay(task)

    fun allDayInstant(date: LocalDate): InstantValue = InstantValue(date.atStartOfDay(ZoneOffset.UTC).toInstant())

    fun allDayDate(value: InstantValue): LocalDate = value.value.atZone(ZoneOffset.UTC).toLocalDate()

    fun localDate(
        value: InstantValue,
        zoneId: ZoneId,
    ): LocalDate = value.value.atZone(zoneId).toLocalDate()

    fun timedInstant(
        date: LocalDate,
        time: LocalTime,
        zoneId: ZoneId,
    ): InstantValue = InstantValue(date.atTime(time).atZone(zoneId).toInstant())
}
