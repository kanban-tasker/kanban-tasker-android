package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.KanbanTask
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

data class SchedulerTaskBlock(
    val task: KanbanTask,
    val startMinute: Int,
    val endMinute: Int,
    val lane: Int,
    val laneCount: Int,
)

object SchedulerLayout {
    fun blocks(
        tasks: List<KanbanTask>,
        date: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<SchedulerTaskBlock> {
        val intervals =
            tasks
                .mapNotNull { task -> task.toInterval(date, zoneId) }
                .sortedWith(compareBy<TaskInterval>(TaskInterval::startMinute, TaskInterval::endMinute, { it.task.id }))
        if (intervals.isEmpty()) return emptyList()

        val groups =
            buildList {
                var current = mutableListOf<TaskInterval>()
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
        return groups.flatMap(::placeGroup)
    }

    private fun placeGroup(group: List<TaskInterval>): List<SchedulerTaskBlock> {
        val active = mutableListOf<PlacedInterval>()
        val placed =
            group.map { interval ->
                active.removeAll { it.endMinute <= interval.startMinute }
                val occupied = active.mapTo(mutableSetOf(), PlacedInterval::lane)
                val lane = generateSequence(0, Int::inc).first { it !in occupied }
                PlacedInterval(interval.task, interval.startMinute, interval.endMinute, lane).also(active::add)
            }
        val laneCount = placed.maxOf(PlacedInterval::lane) + 1
        return placed.map { value ->
            SchedulerTaskBlock(value.task, value.startMinute, value.endMinute, value.lane, laneCount)
        }
    }

    private fun KanbanTask.toInterval(
        date: LocalDate,
        zoneId: ZoneId,
    ): TaskInterval? {
        val anchor = startAt?.value ?: dueAt?.value ?: return null
        val start = anchor.atZone(zoneId)
        if (start.toLocalDate() != date) return null
        val startMinute = start.hour * MINUTES_PER_HOUR + start.minute
        val explicitEnd = endAt?.value.validEnd(date, start, zoneId)
        val dueEnd = dueAt?.value.validEnd(date, start, zoneId, enabled = startAt != null)
        val endMinute =
            (explicitEnd ?: dueEnd)?.let { it.hour * MINUTES_PER_HOUR + it.minute }
                ?: (startMinute + DEFAULT_DURATION_MINUTES)
        return TaskInterval(this, startMinute, endMinute.coerceIn(startMinute + 1, MINUTES_PER_DAY))
    }

    private fun Instant?.validEnd(
        date: LocalDate,
        start: ZonedDateTime,
        zoneId: ZoneId,
        enabled: Boolean = true,
    ): ZonedDateTime? {
        if (!enabled) return null
        return this
            ?.atZone(zoneId)
            ?.takeIf { value -> value.toLocalDate() == date && value.toLocalTime().isAfter(start.toLocalTime()) }
    }

    private data class TaskInterval(
        val task: KanbanTask,
        val startMinute: Int,
        val endMinute: Int,
    )

    private data class PlacedInterval(
        val task: KanbanTask,
        val startMinute: Int,
        val endMinute: Int,
        val lane: Int,
    )

    private const val MINUTES_PER_HOUR = 60
    private const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR
    private const val DEFAULT_DURATION_MINUTES = 60
}
