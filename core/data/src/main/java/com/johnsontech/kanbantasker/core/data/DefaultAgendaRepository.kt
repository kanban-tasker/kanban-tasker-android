package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.CalendarAgenda
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.ScheduleAgenda
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrenceKind
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ScheduleOccurrenceWire
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultAgendaRepository
    @Inject
    constructor(
        private val api: KanbanApiService,
        private val support: RepositorySupport,
    ) : AgendaRepository {
        override suspend fun today(query: AgendaQuery): Outcome<TodayAgenda> =
            support.call { operation ->
                api.readCompleteToday(query, operation::ensureCurrent)
            }

        override suspend fun myPlate(query: AgendaQuery): Outcome<MyPlateAgenda> =
            support.call { operation ->
                api.readCompleteMyPlate(query, operation::ensureCurrent)
            }

        override suspend fun calendar(query: AgendaQuery): Outcome<CalendarAgenda> =
            support.call { operation ->
                api.readCompleteCalendar(query, operation::ensureCurrent)
            }

        override suspend fun schedule(query: AgendaQuery): Outcome<ScheduleAgenda> =
            support.call {
                api.readCompleteSchedule(query)
            }
    }

internal fun ScheduleOccurrenceWire.toDomain(): ScheduleOccurrence =
    ScheduleOccurrence(
        id = id,
        sourceType = sourceType,
        taskId = taskId,
        boardId = boardId,
        workspaceId = workspaceId,
        title = title,
        descriptionPreview = descriptionPreview,
        workspaceName = workspaceName,
        boardName = boardName,
        columnName = columnName,
        tags = tags,
        priority = priority,
        colorKey = colorKey,
        kind = ScheduleOccurrenceKind.fromWireValue(kind),
        startsAt = startsAt,
        endsAt = endsAt,
        taskStartAt = taskStartAt,
        taskDueAt = taskDueAt,
        taskEndAt = taskEndAt,
        isAllDay = isAllDay,
        isCompleted = isCompleted,
        isArchived = isArchived,
        isOverdue = isOverdue,
        isRecurring = isRecurring,
        recurrenceKind = recurrenceKind,
        recurrenceInterval = recurrenceInterval,
        sourceTaskId = sourceTaskId,
    )
