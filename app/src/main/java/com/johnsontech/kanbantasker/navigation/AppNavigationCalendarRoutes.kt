@file:Suppress("FunctionNaming") // Compose routes intentionally use PascalCase.

package com.johnsontech.kanbantasker.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation3.runtime.NavKey
import com.johnsontech.kanbantasker.feature.agenda.CalendarActions
import com.johnsontech.kanbantasker.feature.agenda.CalendarScreen
import com.johnsontech.kanbantasker.feature.agenda.SchedulerActions
import com.johnsontech.kanbantasker.feature.agenda.SchedulerScreen
import com.johnsontech.kanbantasker.feature.shell.AppRoute

@Composable
internal fun AppNavigationHost.CalendarRoute(backStack: MutableList<NavKey>) {
    val state by models.calendar.state.collectAsState()
    CalendarScreen(
        calendarState = state,
        calendarActions = calendarActions(),
        onOpenTask = { target -> backStack.add(AppRoute.TaskEditor(target.workspaceId, target.boardId, target.taskId)) },
        onOpenScheduler = { backStack.navigateToSingleDestination(AppRoute.Scheduler) },
    )
}

@Composable
internal fun AppNavigationHost.SchedulerRoute(backStack: MutableList<NavKey>) {
    val state by models.scheduler.state.collectAsState()
    SchedulerScreen(
        state = state,
        onBack = if (backStack.size > 1) ({ backStack.popNavigationDestination() }) else null,
        actions =
            SchedulerActions(
                selectDate = models.scheduler::selectDate,
                setMode = models.scheduler::setMode,
                movePeriod = models.scheduler::movePeriod,
                setAllWorkspaces = models.scheduler::setAllWorkspaces,
                openFilters = models.scheduler::openFilters,
                dismissFilters = models.scheduler::dismissFilters,
                updateQuery = { value -> models.scheduler.updateDraft { it.copy(query = value) } },
                selectBoard = { value -> models.scheduler.updateDraft { it.copy(boardId = value) } },
                selectColumn = { value -> models.scheduler.updateDraft { it.copy(columnName = value) } },
                selectTag = { value -> models.scheduler.updateDraft { it.copy(tag = value) } },
                selectPriority = { value -> models.scheduler.updateDraft { it.copy(priority = value) } },
                selectDisplayMode = { value -> models.scheduler.updateDraft { it.copy(displayMode = value) } },
                setIncludeArchived = { value -> models.scheduler.updateDraft { it.copy(includeArchived = value) } },
                setExcludeCompleted = { value -> models.scheduler.updateDraft { it.copy(excludeCompleted = value) } },
                resetFilters = models.scheduler::resetDraftFilters,
                applyFilters = models.scheduler::applyFilters,
                refresh = models.scheduler::refresh,
                loadMore = models.scheduler::loadMore,
                searchFacet = models.scheduler::searchFacet,
                loadMoreFacet = models.scheduler::loadMoreFacet,
            ),
        onOpenTask = { target ->
            backStack.add(AppRoute.TaskEditor(target.workspaceId, target.boardId, target.taskId))
        },
        onCreateSlot = { target ->
            backStack.add(
                AppRoute.TaskEditor(
                    workspaceId = target.workspaceId,
                    boardId = target.boardId,
                    initialStartAt =
                        com.johnsontech.kanbantasker.core.model
                            .InstantValue(target.startsAt),
                    initialEndAt =
                        com.johnsontech.kanbantasker.core.model
                            .InstantValue(target.endsAt),
                ),
            )
        },
    )
}

private fun AppNavigationHost.calendarActions() =
    CalendarActions(
        selectDate = models.calendar::selectDate,
        moveMonth = models.calendar::moveMonth,
        refresh = models.calendar::refresh,
        loadMore = models.calendar::loadMore,
        loadPrevious = models.calendar::loadPrevious,
        rememberViewport = models.calendar::rememberViewport,
    )
