package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrenceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class ScheduleOccurrenceLayoutTest {
    private val zone = ZoneId.of("UTC")

    @Test
    fun `overlapping occurrences receive separate lanes`() {
        val blocks =
            ScheduleOccurrenceLayout.timedBlocks(
                listOf(
                    occurrence("one", "2026-08-03T09:00:00Z", "2026-08-03T10:00:00Z"),
                    occurrence("two", "2026-08-03T09:30:00Z", "2026-08-03T10:30:00Z"),
                    occurrence("three", "2026-08-03T11:00:00Z", "2026-08-03T12:00:00Z"),
                ),
                LocalDate.of(2026, 8, 3),
                zone,
            )

        assertEquals(listOf(0, 1, 0), blocks.map(SchedulerOccurrenceBlock::lane))
        assertEquals(listOf(2, 2, 1), blocks.map(SchedulerOccurrenceBlock::laneCount))
    }

    @Test
    fun `multi-day work block is clipped to each visible day`() {
        val occurrence = occurrence("range", "2026-08-03T22:00:00Z", "2026-08-04T02:00:00Z")

        val first = ScheduleOccurrenceLayout.timedBlocks(listOf(occurrence), LocalDate.of(2026, 8, 3), zone).single()
        val second = ScheduleOccurrenceLayout.timedBlocks(listOf(occurrence), LocalDate.of(2026, 8, 4), zone).single()

        assertEquals(22 * 60, first.startMinute)
        assertEquals("10:00 PM–12:00 AM", first.timeLabel(LocalDate.of(2026, 8, 3), zone, Locale.US))
        assertEquals(24 * 60, first.endMinute)
        assertEquals(0, second.startMinute)
        assertEquals(2 * 60, second.endMinute)
    }

    @Test
    fun `month counts distinct occurrence identities and includes all-day entries`() {
        val date = LocalDate.of(2026, 8, 3)
        val allDay = occurrence("all-day", "2026-08-03T00:00:00Z", "2026-08-04T00:00:00Z", isAllDay = true)
        val timed = occurrence("timed", "2026-08-03T09:00:00Z", "2026-08-03T10:00:00Z")

        val counts = ScheduleOccurrenceLayout.countsByDate(listOf(allDay, timed, timed), listOf(date), zone)

        assertEquals(2, counts.getValue(date))
        assertEquals(listOf("all-day"), ScheduleOccurrenceLayout.allDay(listOf(allDay, timed), date, zone).map { it.id })
    }

    @Test
    fun `repeated hour label uses both real offsets even when end precedes start on the grid`() {
        val date = LocalDate.of(2026, 11, 1)
        val detroit = ZoneId.of("America/Detroit")
        val task = occurrence("fold", "2026-11-01T05:30:00Z", "2026-11-01T06:00:00Z")
        val block = ScheduleOccurrenceLayout.timedBlocks(listOf(task), date, detroit).single()

        assertEquals("1:30 AM -04:00–1:00 AM -05:00", block.timeLabel(date, detroit, Locale.US))
        assertEquals(90 to 120, block.startMinute to block.endMinute)
        val nearby = occurrence("nearby", "2026-11-01T05:35:00Z", "2026-11-01T05:45:00Z")
        val overlapping = ScheduleOccurrenceLayout.timedBlocks(listOf(task, nearby), date, detroit)
        assertEquals(listOf(0, 1), overlapping.map { it.lane })
    }

    @Test
    fun `rollback splits disjoint clock ranges and merges overlapping parts of the same task`() {
        val date = LocalDate.of(2026, 11, 1)
        val zoneId = ZoneId.of("America/Detroit")
        val start = "2026-11-01T05:30:00Z"

        fun ranges(end: String) =
            ScheduleOccurrenceLayout
                .timedBlocks(listOf(occurrence("fold", start, end)), date, zoneId)
                .map { it.startMinute to it.endMinute }

        assertEquals(listOf(60 to 75, 90 to 120), ranges("2026-11-01T06:15:00Z"))
        assertEquals(listOf(60 to 120), ranges("2026-11-01T06:35:00Z"))
    }

    @Test
    fun `appointments spanning the date line leave the skipped column empty`() {
        val skipped = LocalDate.of(2011, 12, 30)
        val zone = ZoneId.of("Pacific/Apia")
        val spanning = occurrence("spanning", "2011-12-29T12:00:00Z", "2011-12-30T12:00:00Z")
        val nextDay = occurrence("appointment", "2011-12-30T13:00:00Z", "2011-12-30T14:00:00Z")
        val dates = listOf(skipped.minusDays(1), skipped, skipped.plusDays(1))
        val tasks = listOf(spanning, nextDay)
        assertEquals(listOf(1, 0, 2), ScheduleOccurrenceLayout.countsByDate(tasks, dates, zone).values.toList())
        assertTrue(ScheduleOccurrenceLayout.timedBlocks(tasks, skipped, zone).isEmpty())
        assertTrue(ScheduleOccurrenceLayout.allDay(listOf(spanning.copy(isAllDay = true)), skipped, zone).isEmpty())
    }

    private fun occurrence(
        id: String,
        start: String,
        end: String,
        isAllDay: Boolean = false,
    ) = ScheduleOccurrence(
        id = id,
        taskId = id.hashCode(),
        boardId = 8,
        workspaceId = 3,
        title = id,
        kind = ScheduleOccurrenceKind.WORK_BLOCK,
        startsAt = InstantValue(Instant.parse(start)),
        endsAt = InstantValue(Instant.parse(end)),
        isAllDay = isAllDay,
    )
}
