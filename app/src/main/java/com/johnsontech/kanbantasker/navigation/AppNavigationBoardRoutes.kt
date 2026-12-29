@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation3.runtime.NavKey
import com.johnsontech.kanbantasker.core.ui.ErrorState
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.feature.boards.BoardColumnActions
import com.johnsontech.kanbantasker.feature.boards.BoardContentActions
import com.johnsontech.kanbantasker.feature.boards.BoardNavigationActions
import com.johnsontech.kanbantasker.feature.boards.BoardReadActions
import com.johnsontech.kanbantasker.feature.boards.ColumnManagerReadActions
import com.johnsontech.kanbantasker.feature.boards.KanbanBoardScreen
import com.johnsontech.kanbantasker.feature.boards.MoveTargetActions
import com.johnsontech.kanbantasker.feature.boards.TagCatalogScreen
import com.johnsontech.kanbantasker.feature.boards.TaskEditorOpenRequest
import com.johnsontech.kanbantasker.feature.boards.TaskEditorScreen
import com.johnsontech.kanbantasker.feature.boards.TaskEditorUiState
import com.johnsontech.kanbantasker.feature.boards.TaskOrderReadActions
import com.johnsontech.kanbantasker.feature.shell.AppRoute

@Composable
internal fun AppNavigationHost.BoardDetailRoute(
    route: NavKey,
    backStack: MutableList<NavKey>,
    onChooseAttachment: () -> Unit,
) {
    when (route) {
        is AppRoute.Board -> BoardRoute(route, backStack)
        is AppRoute.Tags -> TagsRoute(route, backStack)
        is AppRoute.TaskEditor -> TaskEditorRoute(route, backStack, onChooseAttachment)
        else -> ErrorState("Unknown board destination.")
    }
}

@Composable
private fun AppNavigationHost.BoardRoute(
    route: AppRoute.Board,
    backStack: MutableList<NavKey>,
) {
    val state by models.board.state.collectAsState()
    LaunchedEffect(route) { models.board.open(route.workspaceId, route.boardId) }
    KanbanBoardScreen(
        state = state,
        navigation =
            BoardNavigationActions(
                back = { backStack.popNavigationDestination() },
                openTask = { backStack.add(AppRoute.TaskEditor(route.workspaceId, route.boardId, it)) },
                createTask = { backStack.add(AppRoute.TaskEditor(route.workspaceId, route.boardId, category = it)) },
                manageTags = { backStack.add(AppRoute.Tags(route.workspaceId, route.boardId)) },
                viewPlans = { backStack.add(AppRoute.Billing) },
            ),
        contentActions = boardContentActions(),
        columnActions =
            BoardColumnActions(
                showManager = models.board::showColumns,
                hideManager = models.board::hideColumns,
                create = models.board::createColumn,
                edit = models.board::editColumn,
                dismissEditor = models.board::dismissColumnEditor,
                updateName = models.board::updateColumnName,
                updateWipLimit = models.board::updateColumnWipLimit,
                updateCompleted = models.board::updateColumnCompleted,
                updateArchive = models.board::updateColumnArchive,
                save = models.board::saveColumn,
                delete = models.board::deleteColumn,
                move = models.board::moveColumn,
                saveOrder = models.board::saveColumnOrder,
                dismissOrderDiscard = models.board::dismissColumnOrderDiscard,
                discardOrder = models.board::discardColumnOrder,
                reads = ColumnManagerReadActions(models.board::readManagedColumns, models.board::refreshManagedColumns),
            ),
    )
}

private fun AppNavigationHost.boardContentActions() =
    BoardContentActions(
        refresh = models.board::refresh,
        search = models.board::setSearch,
        toggleArchived = models.board::toggleArchived,
        sort = models.board::setSort,
        selectColumn = models.board::selectColumn,
        toggleColumn = models.board::toggleColumn,
        moveTask = models.board::move,
        showTaskReorder = models.board::showTaskReorder,
        hideTaskReorder = models.board::hideTaskReorder,
        dismissTaskOrderDiscard = models.board::dismissTaskOrderDiscard,
        discardTaskOrder = models.board::discardTaskOrder,
        moveTaskInDraft = models.board::moveTaskInDraft,
        saveTaskOrder = models.board::saveTaskOrder,
        clearError = models.board::clearError,
        moveTargets =
            MoveTargetActions(
                open = models.board::showMoveTargets,
                close = models.board::hideMoveTargets,
                select = models.board::selectMoveTarget,
                headers = models.board::readMoveTargetHeaders,
                tasks = models.board::readMoveTargetTasks,
                viewport = models.board::rememberMoveTargetViewport,
                refresh = models.board::refreshMoveTargets,
                move = models.board::moveToTarget,
            ),
        reads =
            BoardReadActions(
                visible = models.board::setVisibleColumns,
                viewport = models.board::rememberColumnViewport,
                tasks = models.board::readColumnTasks,
                retryTasks = models.board::retryColumnTasks,
                headerViewport = models.board::rememberHeaderViewport,
                headers = models.board::readColumns,
                focused = models.board::setFocusedColumns,
                retryTags = models.board::retryTagColors,
                restoreViewport = models.board::restoreColumnViewport,
            ),
        taskOrderReads =
            TaskOrderReadActions(
                viewport = models.board::rememberTaskOrderViewport,
                previous = { models.board.readTaskOrder(true) },
                more = { models.board.readTaskOrder(false) },
                refresh = models.board::refreshTaskOrder,
            ),
    )

@Composable
private fun AppNavigationHost.TagsRoute(
    route: AppRoute.Tags,
    backStack: MutableList<NavKey>,
) {
    val state by models.tags.state.collectAsState()
    LaunchedEffect(route.workspaceId) { models.tags.open(route.workspaceId) }
    DisposableEffect(route) {
        onDispose(models.board::refresh)
    }
    TagCatalogScreen(
        state = state,
        onBack = { backStack.popNavigationDestination() },
        onAction = models.tags::onAction,
        onViewPlans = { backStack.add(AppRoute.Billing) },
    )
}

@Composable
private fun AppNavigationHost.TaskEditorRoute(
    route: AppRoute.TaskEditor,
    backStack: MutableList<NavKey>,
    onChooseAttachment: () -> Unit,
) {
    val editorState by models.taskEditor.state.collectAsState()
    LaunchedEffect(route) {
        models.taskEditor.open(
            TaskEditorOpenRequest(route.workspaceId, route.boardId, route.taskId, route.category, route.initialStartAt, route.initialEndAt),
        )
    }
    if (editorState.workspaceId == route.workspaceId &&
        editorState.routeBoardId == route.boardId &&
        editorState.requestedTaskId == route.taskId
    ) {
        editorState.initializationFailure?.let {
            ErrorState(it.message, onRetry = models.taskEditor::retryLoading)
            return
        }
    }
    if (editorState.initializing || !editorState.ownsTaskEditorRoute(route)) {
        LoadingState("Loading task")
        return
    }
    TaskEditorScreen(
        state = editorState,
        onBack = { backStack.popNavigationDestination() },
        onAction = models.taskEditor::onAction,
        onChooseAttachment = onChooseAttachment,
        onOpenDownloadedAttachment = platform.openDownloadedAttachment,
        onShareDownloadedAttachment = platform.shareDownloadedAttachment,
        onViewPlans = { backStack.add(AppRoute.Billing) },
        onTaskSaved = { identity ->
            backStack.popNavigationDestination()
            val parentIndex =
                backStack.indexOfLast { destination ->
                    destination is AppRoute.Board && destination.workspaceId == identity.workspaceId
                }
            if (parentIndex >= 0) {
                backStack[parentIndex] = AppRoute.Board(identity.workspaceId, identity.boardId)
            }
        },
    )
}

internal fun TaskEditorUiState.ownsTaskEditorRoute(route: AppRoute.TaskEditor): Boolean =
    workspaceId == route.workspaceId &&
        routeBoardId == route.boardId &&
        requestedTaskId == route.taskId &&
        (route.taskId == null || taskId == route.taskId)
