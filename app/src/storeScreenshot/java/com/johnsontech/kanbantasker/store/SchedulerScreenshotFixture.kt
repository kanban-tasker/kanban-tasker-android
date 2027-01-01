@file:Suppress("MagicNumber")

package com.johnsontech.kanbantasker.store

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleAgenda
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrenceKind
import com.johnsontech.kanbantasker.feature.agenda.SchedulerActions
import com.johnsontech.kanbantasker.feature.agenda.SchedulerMode
import com.johnsontech.kanbantasker.feature.agenda.SchedulerUiState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

internal fun schedulerScreenshotState() =
    SchedulerUiState(
        selectedWorkspaceId = StoreScreenshotFixtures.workspace.id,
        selectedDate = LocalDate.of(2027, 9, 16),
        today = LocalDate.of(2027, 9, 16),
        zoneId = ZoneOffset.UTC,
        mode = SchedulerMode.DAY,
        agenda =
            ScheduleAgenda(
                from = screenshotInstant("00:00"),
                to = InstantValue(Instant.parse("2027-09-17T00:00:00Z")),
                occurrences =
                    listOf(
                        screenshotBlock(501, "08:00", "09:00"),
                        screenshotBlock(502, "09:30", "10:30"),
                        screenshotBlock(503, "11:00", "12:00"),
                    ),
            ),
    )

private fun screenshotBlock(
    taskId: Int,
    start: String,
    end: String,
): ScheduleOccurrence {
    val task = StoreScreenshotFixtures.tasks.first { it.id == taskId }
    return ScheduleOccurrence(
        id = "store-work-$taskId",
        taskId = task.id,
        boardId = StoreScreenshotFixtures.board.id,
        workspaceId = StoreScreenshotFixtures.workspace.id,
        title = task.title,
        workspaceName = StoreScreenshotFixtures.workspace.name,
        boardName = StoreScreenshotFixtures.board.name,
        columnName = task.category,
        priority = task.effectivePriority.name,
        colorKey = task.effectivePriority.name,
        kind = ScheduleOccurrenceKind.WORK_BLOCK,
        startsAt = screenshotInstant(start),
        endsAt = screenshotInstant(end),
    )
}

private fun screenshotInstant(time: String) = InstantValue(Instant.parse("2027-09-16T$time:00Z"))

internal fun schedulerScreenshotActions() =
    SchedulerActions(
        selectDate = {},
        setMode = {},
        movePeriod = {},
        setAllWorkspaces = {},
        openFilters = {},
        dismissFilters = {},
        updateQuery = {},
        selectBoard = {},
        selectColumn = {},
        selectTag = {},
        selectPriority = {},
        selectDisplayMode = {},
        setIncludeArchived = {},
        setExcludeCompleted = {},
        resetFilters = {},
        applyFilters = {},
        refresh = {},
    )
