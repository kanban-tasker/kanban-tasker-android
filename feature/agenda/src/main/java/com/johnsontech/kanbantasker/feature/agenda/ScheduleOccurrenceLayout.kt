package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrenceKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class SchedulerOccurrenceBlock(
    val occurrence: ScheduleOccurrence,
    val startMinute: Int,
    val endMinute: Int,
    val lane: Int,
    val laneCount: Int,
) {
    fun timeLabel(
        date: LocalDate,
        zone: ZoneId,
        locale: Locale = Locale.getDefault(),
    ): String {
        val start = maxOf(occurrence.startsAt.value, date.atStartOfDay(zone).toInstant()).atZone(zone)
        if (occurrence.kind != ScheduleOccurrenceKind.WORK_BLOCK) {
            val pattern = if (zone.rules.getValidOffsets(start.toLocalDateTime()).size > 1) "h:mm a XXX" else "h:mm a"
            return start.format(DateTimeFormatter.ofPattern(pattern, locale))
        }
        val end = minOf(occurrence.endsAt.value, date.plusDays(1).atStartOfDay(zone).toInstant()).atZone(zone)
        val repeated = listOf(start, end).any { zone.rules.getValidOffsets(it.toLocalDateTime()).size > 1 }
        val pattern = if (repeated || start.offset != end.offset) "h:mm a XXX" else "h:mm a"
        val format = DateTimeFormatter.ofPattern(pattern, locale)
        return "${start.format(format)}–${end.format(format)}"
    }
}

object ScheduleOccurrenceLayout {
    fun timedBlocks(
        occurrences: List<ScheduleOccurrence>,
        date: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<SchedulerOccurrenceBlock> {
        val intervals =
            occurrences
                .asSequence()
                .filterNot(ScheduleOccurrence::isAllDay)
                .flatMap { occurrence -> occurrence.toIntervals(date, zoneId) }
                .sortedWith(
                    compareBy<OccurrenceInterval>(
                        OccurrenceInterval::startMinute,
                        OccurrenceInterval::endMinute,
                        { interval -> interval.occurrence.id },
                    ),
                ).toList()
        if (intervals.isEmpty()) return emptyList()
        return overlapGroups(intervals).flatMap(::placeGroup)
    }

    fun allDay(
        occurrences: List<ScheduleOccurrence>,
        date: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<ScheduleOccurrence> =
        occurrences
            .asSequence()
            .filter(ScheduleOccurrence::isAllDay)
            .filter { occurrence -> occurrence.overlaps(date, zoneId) }
            .distinctBy(ScheduleOccurrence::id)
            .sortedWith(compareBy(ScheduleOccurrence::startsAt, ScheduleOccurrence::title))
            .toList()

    fun countsByDate(
        occurrences: List<ScheduleOccurrence>,
        dates: List<LocalDate>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Map<LocalDate, Int> =
        dates.associateWith { date ->
            occurrences
                .asSequence()
                .filter { it.overlaps(date, zoneId) }
                .distinctBy(ScheduleOccurrence::id)
                .count()
        }

    fun onDate(
        occurrences: List<ScheduleOccurrence>,
        date: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<ScheduleOccurrence> =
        occurrences
            .asSequence()
            .filter { it.overlaps(date, zoneId) }
            .distinctBy(ScheduleOccurrence::id)
            .sortedWith(compareBy(ScheduleOccurrence::startsAt, ScheduleOccurrence::title))
            .toList()

    private fun overlapGroups(intervals: List<OccurrenceInterval>): List<List<OccurrenceInterval>> =
        buildList {
            var current = mutableListOf<OccurrenceInterval>()
            var groupEnd = -1
            intervals.forEach { interval ->
                if (current.isNotEmpty() && interval.startMinute >= groupEnd) {
                    add(current)
                    current = mutableListOf()
                    groupEnd = -1
                }
                current += interval
                groupEnd = maxOf(groupEnd, interval.endMinute)
            }
            if (current.isNotEmpty()) add(current)
        }

    private fun placeGroup(group: List<OccurrenceInterval>): List<SchedulerOccurrenceBlock> {
        val active = mutableListOf<PlacedOccurrence>()
        val placed =
            group.map { interval ->
                active.removeAll { it.endMinute <= interval.startMinute }
                val occupied = active.mapTo(mutableSetOf(), PlacedOccurrence::lane)
                val lane = generateSequence(0, Int::inc).first { it !in occupied }
                PlacedOccurrence(interval.occurrence, interval.startMinute, interval.endMinute, lane).also(active::add)
            }
        val laneCount = placed.maxOf(PlacedOccurrence::lane) + 1
        return placed.map { value ->
            SchedulerOccurrenceBlock(value.occurrence, value.startMinute, value.endMinute, value.lane, laneCount)
        }
    }

    private fun ScheduleOccurrence.toIntervals(
        date: LocalDate,
        zoneId: ZoneId,
    ): List<OccurrenceInterval> {
        val dayStart = date.atStartOfDay(zoneId).toInstant()
        val dayEnd = date.plusDays(1).atStartOfDay(zoneId).toInstant()
        if (kind != ScheduleOccurrenceKind.WORK_BLOCK) {
            if (startsAt.value !in dayStart..<dayEnd) return emptyList()
            val startMinute =
                startsAt.value
                    .atZone(zoneId)
                    .toLocalTime()
                    .minuteOfDay()
            // Reserve the marker's card space in wall minutes on its start day.
            return listOf(OccurrenceInterval(this, startMinute, minOf(startMinute + MARKER_MINUTES, 24 * MINUTES_PER_HOUR)))
        }
        val from = maxOf(startsAt.value, dayStart)
        val to = minOf(endsAt.value, dayEnd)
        if (from >= to) return emptyList()
        return workIntervals(from, to, zoneId)
    }

    private fun ScheduleOccurrence.workIntervals(
        from: Instant,
        to: Instant,
        zoneId: ZoneId,
    ): List<OccurrenceInterval> {
        val first = from.atZone(zoneId)
        val startMinute = first.toLocalTime().minuteOfDay()
        // The exclusive end can be the instant the clock moves back.
        val last = maxOf(from, to.minusNanos(1)).atZone(zoneId)
        val endMinute = last.toLocalTime().minuteOfDay() + 1
        if (first.offset.totalSeconds <= last.offset.totalSeconds) {
            return listOf(OccurrenceInterval(this, startMinute, endMinute))
        }

        val rollback = requireNotNull(zoneId.rules.nextTransition(from)).instant
        val before =
            rollback
                .minusNanos(1)
                .atZone(zoneId)
                .toLocalTime()
                .minuteOfDay() + 1
        val after = rollback.atZone(zoneId).toLocalTime().minuteOfDay()
        return if (endMinute < startMinute) {
            listOf(OccurrenceInterval(this, after, endMinute), OccurrenceInterval(this, startMinute, before))
        } else {
            listOf(OccurrenceInterval(this, minOf(startMinute, after), maxOf(endMinute, before)))
        }
    }

    private fun LocalTime.minuteOfDay(): Int = hour * MINUTES_PER_HOUR + minute

    private fun ScheduleOccurrence.overlaps(
        date: LocalDate,
        zoneId: ZoneId,
    ): Boolean {
        val dayStart = date.atStartOfDay(zoneId).toInstant()
        val dayEnd = date.plusDays(1).atStartOfDay(zoneId).toInstant()
        if (kind != ScheduleOccurrenceKind.WORK_BLOCK) return startsAt.value >= dayStart && startsAt.value < dayEnd
        return dayStart < dayEnd && startsAt.value < dayEnd && endsAt.value > dayStart
    }

    private data class OccurrenceInterval(
        val occurrence: ScheduleOccurrence,
        val startMinute: Int,
        val endMinute: Int,
    )

    private data class PlacedOccurrence(
        val occurrence: ScheduleOccurrence,
        val startMinute: Int,
        val endMinute: Int,
        val lane: Int,
    )

    private const val MINUTES_PER_HOUR = 60
    private const val MARKER_MINUTES = 30
}
