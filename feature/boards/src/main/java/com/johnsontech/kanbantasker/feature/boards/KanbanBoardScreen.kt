@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences
import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.designsystem.LocalHostedCatalog
import com.johnsontech.kanbantasker.core.ui.OperationErrorAction
import com.johnsontech.kanbantasker.core.ui.coordinateOperationErrorSnackbar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KanbanBoardScreen(
    state: BoardUiState,
    navigation: BoardNavigationActions,
    contentActions: BoardContentActions,
    columnActions: BoardColumnActions,
    modifier: Modifier = Modifier,
) {
    val board = state.read.board
    val snackbarHost = remember { SnackbarHostState() }
    BoardErrorEffect(
        state.error.takeIf { board != null },
        state.retryAction,
        snackbarHost,
        BoardRetryCallbacks(
            refresh = contentActions.refresh,
            viewPlans = navigation.viewPlans,
            clearError = { captured -> if (state.error === captured) contentActions.clearError() },
        ),
    )
    BoxWithConstraints(modifier) {
        val layout = BoardLayoutPolicy.resolve(LocalTaskDisplayPreferences.current.boardLayout, maxWidth)
        CompositionLocalProvider(LocalBoardLayout provides layout) {
            Scaffold(
                Modifier.fillMaxSize(),
                topBar = {
                    BoardTopBar(board?.name, navigation, contentActions.refresh, columnActions.showManager, layout)
                },
                snackbarHost = { SnackbarHost(snackbarHost) },
            ) { padding ->
                when {
                    state.loading && board == null -> LoadingState("Loading board", Modifier.padding(padding))
                    state.error != null && board == null ->
                        InitialBoardErrorState(
                            error = state.error,
                            onRetry = contentActions.refresh,
                            onViewPlans = navigation.viewPlans,
                            modifier = Modifier.padding(padding),
                        )
                    board != null ->
                        com.johnsontech.kanbantasker.core.ui.BoardTaskDisplayScope(state.workspaceId) {
                            BoardContent(
                                state = state,
                                actions = contentActions,
                                navigation = navigation,
                                columnActions = columnActions,
                                modifier = Modifier.padding(padding),
                            )
                        }
                }
            }
        }
    }
    BoardScreenOverlays(state, navigation, contentActions, columnActions)
}

@Composable
private fun BoardScreenOverlays(
    state: BoardUiState,
    navigation: BoardNavigationActions,
    contentActions: BoardContentActions,
    columnActions: BoardColumnActions,
) {
    state.read.board?.let {
        ColumnManagerSheet(
            visible = state.columnsVisible,
            state = state.columnManager,
            catalog = state.columnCatalog,
            reads = columnActions.reads,
            columns =
                state.columnCatalog.headers.items
                    .map { row -> row.column },
            onDismiss = columnActions.hideManager,
            onDismissDiscard = columnActions.dismissOrderDiscard,
            onDiscard = columnActions.discardOrder,
            onCreate = columnActions.create,
            onEdit = columnActions.edit,
            onMove = columnActions.move,
            onSaveOrder = columnActions.saveOrder,
            onViewPlans = navigation.viewPlans,
            onDelete = columnActions.delete,
        )
        TaskReorderSheet(
            state = state.taskReorder,
            onDismiss = contentActions.hideTaskReorder,
            onDismissDiscard = contentActions.dismissTaskOrderDiscard,
            onDiscard = contentActions.discardTaskOrder,
            onMove = contentActions.moveTaskInDraft,
            onSave = contentActions.saveTaskOrder,
            reads = contentActions.taskOrderReads,
            onViewPlans = navigation.viewPlans,
        )
    }
    ColumnEditorDialog(
        state = state.columnEditor,
        readReady = !state.columnCatalog.active || state.columnCatalog.ready,
        onNameChange = columnActions.updateName,
        onWipLimitChange = columnActions.updateWipLimit,
        onCompletedChange = columnActions.updateCompleted,
        onArchiveChange = columnActions.updateArchive,
        onDismiss = columnActions.dismissEditor,
        onSave = columnActions.save,
        onViewPlans = navigation.viewPlans,
        onDismissError = contentActions.clearError,
        onRefresh = contentActions.refresh,
    )
}

@Composable
private fun BoardErrorEffect(
    error: AppError?,
    retryAction: BoardRetryAction?,
    snackbarHost: SnackbarHostState,
    retryCallbacks: BoardRetryCallbacks,
) {
    val latestCallbacks by rememberUpdatedState(retryCallbacks)
    val commerceVisible = LocalCommerceVisible.current
    val hostedCatalog = LocalHostedCatalog.current
    LaunchedEffect(error, snackbarHost, commerceVisible, hostedCatalog) {
        val capturedError = error ?: return@LaunchedEffect
        val capturedRetryAction = retryAction
        val capturedCallbacks = retryCallbacks
        coordinateOperationErrorSnackbar(
            error = capturedError,
            hostedCatalog = hostedCatalog,
            showSnackbar = { presentation ->
                if (!commerceVisible && presentation.action == OperationErrorAction.VIEW_PLANS) {
                    snackbarHost.showSnackbar("This feature is unavailable on this server.", withDismissAction = true)
                    false
                } else {
                    snackbarHost.showSnackbar(
                        message = presentation.message,
                        actionLabel = presentation.actionLabel,
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    ) == SnackbarResult.ActionPerformed
                }
            },
            performAction = { action ->
                when (action) {
                    OperationErrorAction.RETRY -> performBoardRetry(capturedRetryAction, capturedCallbacks)
                    OperationErrorAction.VIEW_PLANS -> capturedCallbacks.viewPlans()
                }
            },
            onConsumed = { consumedError -> latestCallbacks.clearError(consumedError) },
        )
    }
}

private fun performBoardRetry(
    retryAction: BoardRetryAction?,
    callbacks: BoardRetryCallbacks,
) {
    when (retryAction) {
        null,
        BoardRetryAction.Refresh,
        -> callbacks.refresh()
    }
}

private data class BoardRetryCallbacks(
    val refresh: () -> Unit,
    val viewPlans: () -> Unit,
    val clearError: (AppError) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoardTopBar(
    boardName: String?,
    navigation: BoardNavigationActions,
    onRefresh: () -> Unit,
    onShowColumns: () -> Unit,
    layout: BoardLayout,
) {
    var menuVisible by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(boardName ?: "Board", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = navigation.back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
        },
        actions = {
            BoardDisplayOptionsMenu(layout)
            IconButton(onClick = onShowColumns) { Icon(Icons.Outlined.ViewColumn, "Manage columns") }
            IconButton(onClick = { menuVisible = true }) { Icon(Icons.Outlined.MoreVert, "Board actions") }
            DropdownMenu(expanded = menuVisible, onDismissRequest = { menuVisible = false }) {
                DropdownMenuItem(
                    text = { Text("Manage tags") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Label, contentDescription = null) },
                    onClick = {
                        menuVisible = false
                        navigation.manageTags()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Refresh") },
                    leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                    onClick = {
                        menuVisible = false
                        onRefresh()
                    },
                )
            }
        },
    )
}
