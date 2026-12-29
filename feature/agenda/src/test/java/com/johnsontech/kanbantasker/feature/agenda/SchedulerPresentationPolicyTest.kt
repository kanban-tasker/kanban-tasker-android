package com.johnsontech.kanbantasker.feature.agenda

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class SchedulerPresentationPolicyTest {
    @Test
    fun `gap slots are unavailable and valid slots always last thirty elapsed minutes`() {
        val zone = ZoneId.of("America/Detroit")
        val state = SchedulerUiState(selectedWorkspaceId = 3, filters = SchedulerFilters(boardId = 8))
        val spring = LocalDate.of(2026, 3, 8)
        assertNull(SchedulerPresentationPolicy.slotTarget(state, spring, 120, zone))
        assertNull(SchedulerPresentationPolicy.slotTarget(state, spring, 150, zone))

        val beforeGap = requireNotNull(SchedulerPresentationPolicy.slotTarget(state, spring, 90, zone))
        assertEquals(Instant.parse("2026-03-08T06:30:00Z"), beforeGap.startsAt)
        assertEquals(Instant.parse("2026-03-08T07:00:00Z"), beforeGap.endsAt)

        val overlap = requireNotNull(SchedulerPresentationPolicy.slotTarget(state, LocalDate.of(2026, 11, 1), 90, zone))
        assertEquals(Instant.parse("2026-11-01T05:30:00Z"), overlap.startsAt)
        assertEquals(Instant.parse("2026-11-01T06:00:00Z"), overlap.endsAt)
    }

    @Test
    fun `work week is Monday through Friday while regular week honors locale`() {
        val selected = LocalDate.of(2026, 8, 5)

        val week = SchedulerPresentationPolicy.visibleDates(SchedulerMode.WEEK, selected, DayOfWeek.SUNDAY)
        val workWeek = SchedulerPresentationPolicy.visibleDates(SchedulerMode.WORK_WEEK, selected, DayOfWeek.SUNDAY)

        assertEquals(LocalDate.of(2026, 8, 2), week.first())
        assertEquals(LocalDate.of(2026, 8, 3), workWeek.first())
        assertEquals(LocalDate.of(2026, 8, 7), workWeek.last())
    }

    @Test
    fun `month request covers all forty two visible cells`() {
        val range =
            SchedulerPresentationPolicy.range(
                SchedulerMode.MONTH,
                LocalDate.of(2026, 8, 5),
                ZoneId.of("UTC"),
                DayOfWeek.SUNDAY,
            )

        assertEquals(Instant.parse("2026-07-26T00:00:00Z"), range.from)
        assertEquals(Instant.parse("2026-09-06T00:00:00Z"), range.to)
    }

    @Test
    fun `slot creation requires a board and produces a thirty minute work block`() {
        val date = LocalDate.of(2026, 8, 3)
        val withoutBoard = SchedulerUiState(selectedWorkspaceId = 3)
        val withBoard =
            withoutBoard.copy(
                filters = SchedulerFilters(boardId = 8),
                filterOptions = SchedulerFilterOptions(boards = listOf(SchedulerBoardOption(8, "Product", workspaceId = 3))),
            )

        assertNull(SchedulerPresentationPolicy.slotTarget(withoutBoard, date, 9 * 60, ZoneId.of("UTC")))
        val target = SchedulerPresentationPolicy.slotTarget(withBoard, date, 9 * 60, ZoneId.of("UTC"))
        assertEquals(Instant.parse("2026-08-03T09:00:00Z"), target?.startsAt)
        assertEquals(Instant.parse("2026-08-03T09:30:00Z"), target?.endsAt)
    }
}
