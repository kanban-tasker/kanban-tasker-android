@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation3.runtime.NavKey
import com.johnsontech.kanbantasker.core.ui.BoardChoiceActions
import com.johnsontech.kanbantasker.core.ui.ErrorState
import com.johnsontech.kanbantasker.feature.account.AccountNavigationActions
import com.johnsontech.kanbantasker.feature.account.AccountScreen
import com.johnsontech.kanbantasker.feature.agenda.AgendaQuickTaskActions
import com.johnsontech.kanbantasker.feature.agenda.MyPlateActions
import com.johnsontech.kanbantasker.feature.agenda.MyPlateFilterActions
import com.johnsontech.kanbantasker.feature.agenda.MyPlateNavigationActions
import com.johnsontech.kanbantasker.feature.agenda.MyPlateNavigationIntent
import com.johnsontech.kanbantasker.feature.agenda.MyPlateScreen
import com.johnsontech.kanbantasker.feature.agenda.MyPlateWorkspaceActions
import com.johnsontech.kanbantasker.feature.agenda.TodayActions
import com.johnsontech.kanbantasker.feature.agenda.TodayNavigationActions
import com.johnsontech.kanbantasker.feature.agenda.TodayNavigationIntent
import com.johnsontech.kanbantasker.feature.agenda.TodayQuickTaskActions
import com.johnsontech.kanbantasker.feature.agenda.TodayScreen
import com.johnsontech.kanbantasker.feature.agenda.TodayWorkspaceActions
import com.johnsontech.kanbantasker.feature.boards.BoardsActions
import com.johnsontech.kanbantasker.feature.boards.BoardsNavigationActions
import com.johnsontech.kanbantasker.feature.boards.BoardsScreen
import com.johnsontech.kanbantasker.feature.shell.AppRoute

@Composable
internal fun AppNavigationHost.TopLevelRoute(
    route: NavKey,
    backStack: MutableList<NavKey>,
) {
    when (route) {
        AppRoute.Today -> TodayRoute(backStack)
        AppRoute.Boards -> BoardsLibraryRoute(backStack)
        AppRoute.MyPlate -> MyPlateRoute(backStack)
        AppRoute.Calendar -> CalendarRoute(backStack)
        AppRoute.Scheduler -> SchedulerRoute(backStack)
        AppRoute.More -> MoreRoute(backStack)
        else -> ErrorState("Unknown top-level destination.")
    }
}

@Composable
private fun AppNavigationHost.TodayRoute(backStack: MutableList<NavKey>) {
    val state by models.today.state.collectAsState()
    TodayScreen(
        state = state,
        actions =
            TodayActions(
                refresh = models.today::refresh,
                dismissError = models.today::dismissError,
                setFocus = models.today::setFocus,
                toggleSection = models.today::toggleSection,
                loadMore = models.today::loadMore,
                loadPrevious = models.today::loadPrevious,
                rememberViewport = models.today::rememberViewport,
                openTask = { id -> navigateToTask(todayTasks(state), id, backStack, models.boards) },
                openLists = { backStack.add(AppRoute.Lists) },
                workspace =
                    TodayWorkspaceActions(
                        openSelector = models.today::openWorkspaceSelector,
                        dismissSelector = models.today::dismissWorkspaceSelector,
                        selectAll = models.today::selectAllWorkspaces,
                        selectWorkspace = models.today::selectWorkspace,
                        retrySelection = models.today::retryWorkspaceSelection,
                        choices =
                            models.today.workspaceChoiceActions(),
                    ),
                quickTask = todayQuickTaskActions(),
                navigation =
                    TodayNavigationActions(
                        requestKora = models.today::requestKora,
                        navigate = { intent -> handleTodayNavigation(intent, backStack) },
                        consume = models.today::consumeNavigation,
                    ),
                viewPlans = { backStack.add(AppRoute.Billing) },
            ),
    )
}

private fun AppNavigationHost.todayQuickTaskActions() =
    TodayQuickTaskActions(
        request = models.today::requestQuickTask,
        selectWorkspace = models.today::selectQuickTaskWorkspace,
        selectBoard = models.today::selectQuickTaskBoard,
        retryBoards = models.today::retryQuickTaskBoards,
        dismissPicker = models.today::dismissQuickTask,
        confirmOpenBoards = models.today::confirmOpenBoards,
        dismissBoardRequirement = models.today::dismissBoardRequirement,
        boardChoices =
            BoardChoiceActions(
                search = { models.today.searchQuickTaskBoards(it) },
                loadMore = { models.today.loadMoreQuickTaskBoards() },
                retry = { models.today.retryQuickTaskBoardChoices() },
                loadEarlier = { models.today.loadEarlierQuickTaskBoards() },
                observe = { models.today.observeQuickTaskBoards(it) },
            ),
        workspaceChoices =
            models.today.workspaceChoiceActions(),
    )

private fun AppNavigationHost.handleTodayNavigation(
    intent: TodayNavigationIntent,
    backStack: MutableList<NavKey>,
) {
    when (intent) {
        TodayNavigationIntent.OpenKora -> backStack.add(AppRoute.Kora)
        is TodayNavigationIntent.OpenTaskEditor ->
            backStack.add(AppRoute.TaskEditor(intent.workspaceId, intent.boardId))
        is TodayNavigationIntent.OpenBoards -> {
            intent.workspaceId?.let(models.boards::selectWorkspace)
            backStack.add(AppRoute.Boards)
        }
    }
}

@Composable
private fun AppNavigationHost.BoardsLibraryRoute(backStack: MutableList<NavKey>) {
    val state by models.boards.state.collectAsState()
    BoardsScreen(
        state = state,
        navigation =
            BoardsNavigationActions(
                openBoard = { workspaceId, boardId -> backStack.add(AppRoute.Board(workspaceId, boardId)) },
                viewPlans = { backStack.add(AppRoute.Billing) },
            ),
        actions =
            BoardsActions(
                openWorkspaceChoices = models.boards::openWorkspaceChoices,
                closeWorkspaceChoices = models.boards::closeWorkspaceChoices,
                workspaceChoices =
                    models.boards.workspaceChoiceActions(),
                refresh = models.boards::refresh,
                selectWorkspace = models.boards::selectWorkspace,
                search = models.boards::setSearch,
                openCreate = models.boards::openCreate,
                openEdit = models.boards::openCatalogEdit,
                dismissEditor = models.boards::dismissEditor,
                updateName = models.boards::updateEditorName,
                updateDescription = models.boards::updateEditorDescription,
                submitEditor = models.boards::submitEditor,
                archive = models.boards::archive,
                clearError = models.boards::clearError,
                inspect = models.boards::inspectBoard,
                loadMore = models.boards::loadMore,
                startOfList = models.boards::startOfList,
                rememberViewport = models.boards::rememberViewport,
            ),
    )
}

@Composable
private fun AppNavigationHost.MyPlateRoute(backStack: MutableList<NavKey>) {
    val state by models.myPlate.state.collectAsState()
    LaunchedEffect(backStack.lastOrNull()) {
        if (backStack.lastOrNull() == AppRoute.MyPlate) models.myPlate.windowActions.resume()
    }
    MyPlateScreen(
        state = state,
        actions =
            MyPlateActions(
                setQuery = models.myPlate::setQuery,
                setGrouping = models.myPlate::setGrouping,
                toggleGroup = models.myPlate::toggleGroup,
                loadMoreGroups = models.myPlate::loadMoreGroups,
                loadMoreGroupTasks = models.myPlate::loadMoreGroupTasks,
                rememberViewport = models.myPlate.windowActions::rememberViewport,
                continueWindow = models.myPlate.windowActions::continueWindow,
                openWindowTask = { key, target, token ->
                    if (models.myPlate.windowActions.admitTask(key, target.taskId, token)) {
                        backStack.add(AppRoute.TaskEditor(target.workspaceId, target.boardId, target.taskId))
                    }
                },
                refresh = models.myPlate::refresh,
                dismissError = models.myPlate::dismissError,
                workspace = myPlateWorkspaceActions(),
                filters = myPlateFilterActions(),
                quickTask = myPlateQuickTaskActions(),
                navigation =
                    MyPlateNavigationActions(
                        openKora = { backStack.add(AppRoute.Kora) },
                        openTask = { target ->
                            backStack.add(AppRoute.TaskEditor(target.workspaceId, target.boardId, target.taskId))
                        },
                        navigate = { intent -> handleMyPlateNavigation(intent, backStack) },
                        consume = models.myPlate::consumeNavigation,
                    ),
                viewPlans = { backStack.add(AppRoute.Billing) },
            ),
    )
}

private fun AppNavigationHost.myPlateQuickTaskActions() =
    AgendaQuickTaskActions(
        request = models.myPlate::requestQuickTask,
        selectWorkspace = models.myPlate::selectQuickTaskWorkspace,
        selectBoard = models.myPlate::selectQuickTaskBoard,
        retryBoards = models.myPlate::retryQuickTaskBoards,
        dismissPicker = models.myPlate::dismissQuickTask,
        confirmOpenBoards = models.myPlate::confirmOpenBoards,
        dismissBoardRequirement = models.myPlate::dismissBoardRequirement,
        boardChoices =
            BoardChoiceActions(
                search = { models.myPlate.searchQuickTaskBoards(it) },
                loadMore = { models.myPlate.loadMoreQuickTaskBoards() },
                retry = { models.myPlate.retryQuickTaskBoardChoices() },
                loadEarlier = { models.myPlate.loadEarlierQuickTaskBoards() },
                observe = { models.myPlate.observeQuickTaskBoards(it) },
            ),
        workspaceChoices =
            models.myPlate.workspaceChoiceActions(),
    )

private fun AppNavigationHost.myPlateWorkspaceActions() =
    MyPlateWorkspaceActions(
        openSelector = models.myPlate::openWorkspaceSelector,
        dismissSelector = models.myPlate::dismissWorkspaceSelector,
        selectAll = models.myPlate::selectAllWorkspaces,
        selectWorkspace = models.myPlate::selectWorkspace,
        retrySelection = models.myPlate::retryWorkspaceSelection,
        choices =
            models.myPlate.workspaceChoiceActions(),
    )

private fun AppNavigationHost.myPlateFilterActions() =
    MyPlateFilterActions(
        open = models.myPlate::openFilters,
        dismiss = models.myPlate::dismissFilters,
        setDraftBoard = models.myPlate::setDraftBoard,
        setDraftPriority = models.myPlate::setDraftPriority,
        setDraftIncludeArchived = models.myPlate::setDraftIncludeArchived,
        resetDraft = models.myPlate::resetDraftFilters,
        apply = models.myPlate::applyFilters,
        removeBoard = models.myPlate::removeBoardFilter,
        removePriority = models.myPlate::removePriorityFilter,
        removeArchived = models.myPlate::removeArchivedFilter,
        searchBoards = models.myPlate::searchBoardOptions,
        moreBoards = models.myPlate::loadMoreBoardOptions,
        retryBoards = models.myPlate::retryBoardOptions,
        previousBoards = models.myPlate.windowActions::previousBoards,
        rememberBoards = models.myPlate.windowActions::rememberBoards,
        continueBoards = models.myPlate.windowActions::continueBoards,
    )

private fun AppNavigationHost.handleMyPlateNavigation(
    intent: MyPlateNavigationIntent,
    backStack: MutableList<NavKey>,
) {
    when (intent) {
        is MyPlateNavigationIntent.OpenTaskEditor ->
            backStack.add(AppRoute.TaskEditor(intent.workspaceId, intent.boardId))
        is MyPlateNavigationIntent.OpenBoards -> {
            intent.workspaceId?.let(models.boards::selectWorkspace)
            backStack.add(AppRoute.Boards)
        }
    }
}

@Composable
private fun AppNavigationHost.MoreRoute(backStack: MutableList<NavKey>) {
    val viewModel = hiltViewModel<com.johnsontech.kanbantasker.feature.account.MoreViewModel>()
    val state by viewModel.state.collectAsState()
    AccountScreen(
        state,
        AccountNavigationActions(
            scheduler = { backStack.navigateToSingleDestination(AppRoute.Scheduler) },
            workspaces = { backStack.add(AppRoute.Workspaces) },
            lists = { backStack.add(AppRoute.Lists) },
            ai = { backStack.add(AppRoute.Kora) },
            billing = { backStack.add(AppRoute.Billing) },
            settings = { backStack.add(AppRoute.AccountSettings) },
            feedback = { backStack.add(AppRoute.Feedback) },
            refresh = viewModel::refresh,
            dismissError = viewModel::dismissError,
        ),
    )
}
