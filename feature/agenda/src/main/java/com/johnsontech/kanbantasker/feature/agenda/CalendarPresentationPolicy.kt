package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.QualifiedTaskIdentity
import com.johnsontech.kanbantasker.core.model.TaskDueDate
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale

typealias AgendaTaskTarget = QualifiedTaskIdentity

object CalendarPresentationPolicy {
    fun groupDueTasks(
        tasks: List<KanbanTask>,
        currentWorkspaceId: Int?,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Map<LocalDate, List<KanbanTask>> =
        tasks
            .asSequence()
            .mapNotNull { task ->
                val date = TaskDueDate.calendarDate(task, zoneId) ?: return@mapNotNull null
                date to task
            }.distinctBy { (_, task) ->
                Triple(task.workspaceId ?: currentWorkspaceId, task.boardId, task.id)
            }.groupBy(keySelector = { it.first }, valueTransform = { it.second })

    fun firstDayOfWeek(locale: Locale = Locale.getDefault()) = WeekFields.of(locale).firstDayOfWeek

    fun weekdayLabels(locale: Locale = Locale.getDefault()): List<String> {
        val first = firstDayOfWeek(locale)
        val formatter = DateTimeFormatter.ofPattern("EEE", locale)
        return List(DAYS_PER_WEEK) { offset ->
            LocalDate
                .of(2027, 1, 4)
                .with(first)
                .plusDays(offset.toLong())
                .format(formatter)
        }
    }

    fun target(
        task: KanbanTask,
        currentWorkspaceId: Int?,
    ): AgendaTaskTarget? =
        (task.workspaceId ?: currentWorkspaceId)?.let { workspaceId ->
            AgendaTaskTarget(workspaceId, task.boardId, task.id)
        }

    private const val DAYS_PER_WEEK = 7
}
