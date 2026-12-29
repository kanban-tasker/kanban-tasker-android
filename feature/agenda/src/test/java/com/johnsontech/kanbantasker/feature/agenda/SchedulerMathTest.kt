package com.johnsontech.kanbantasker.feature.agenda

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.YearMonth

class SchedulerMathTest {
    @Test fun `month grid always contains 42 cells`() {
        assertEquals(42, SchedulerMath.monthCells(YearMonth.of(2026, 8)).size)
    }

    @Test fun `month grid honors first day of week`() {
        assertEquals(DayOfWeek.MONDAY, SchedulerMath.monthCells(YearMonth.of(2026, 8), DayOfWeek.MONDAY).first().dayOfWeek)
    }
}
