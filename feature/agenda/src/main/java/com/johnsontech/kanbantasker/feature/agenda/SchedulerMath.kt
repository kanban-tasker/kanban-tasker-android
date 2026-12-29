package com.johnsontech.kanbantasker.feature.agenda

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

object SchedulerMath {
    fun monthCells(
        month: YearMonth,
        firstDayOfWeek: DayOfWeek = DayOfWeek.SUNDAY,
    ): List<LocalDate> {
        val first = month.atDay(1)
        val offset = Math.floorMod(first.dayOfWeek.value - firstDayOfWeek.value, 7)
        val start = first.minusDays(offset.toLong())
        return List(42) { start.plusDays(it.toLong()) }
    }

    fun weekDays(
        date: LocalDate,
        workWeek: Boolean,
        firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
    ): List<LocalDate> {
        val start = date.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        return List(if (workWeek) 5 else 7) { start.plusDays(it.toLong()) }
    }
}
