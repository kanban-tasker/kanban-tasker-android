@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.designsystem.LocalHostedCatalog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.EmptyState
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.OperationErrorAction
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceContent
import com.johnsontech.kanbantasker.core.ui.coordinateOperationErrorSnackbar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardsScreen(
    state: BoardsUiState,
    navigation: BoardsNavigationActions,
    actions: BoardsActions,
    modifier: Modifier = Modifier,
) {
    var workspacePicker by remember { mutableStateOf(false) }
    var archiving by remember(state.workspaceId, state.catalog?.readerGeneration) { mutableStateOf<BoardCatalogItem?>(null) }
    val snackbarHost = remember { SnackbarHostState() }
    val loadedError = state.error.takeIf { state.libraryBoards.isNotEmpty() }
    val boardCount = state.catalog?.allBoardCount ?: state.boards.size.takeIf { state.catalog == null }
    BoardsErrorEffect(
        loadedError,
        state.retryAction,
        snackbarHost,
        BoardsErrorCallbacks(
            navigation = navigation,
            actions = actions,
            onConsumed = { captured -> if (state.error === captured) actions.clearError() },
        ),
    )
    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = { Text("Boards") },
                actions = { IconButton(onClick = actions.refresh) { Icon(Icons.Outlined.Refresh, "Refresh boards") } },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = actions.openCreate) { Icon(Icons.Outlined.Add, "Create board") }
        },
        snackbarHost = { SnackbarHost(snackbarHost) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            WorkspaceContextCard(state.selectedWorkspace, boardCount, {
                actions.openWorkspaceChoices()
                workspacePicker = true
            })
            BoardSearchField(state.search, actions.search)
            BoardCatalogControls(state.catalog, actions)
            BoardsContent(
                state = state,
                onRefresh = actions.refresh,
                onOpenBoard = navigation.openBoard,
                onEdit = actions.openEdit,
                onArchive = { archiving = it },
                onViewPlans = navigation.viewPlans,
                onInspect = actions.inspect,
                onRememberViewport = actions.rememberViewport,
                onLoadMore = actions.loadMore,
            )
        }
    }
    BoardWorkspacePicker(workspacePicker, state, actions) { workspacePicker = false }
    BoardEditorDialog(state.editor, actions, navigation.viewPlans)
    archiving?.let { board ->
        DeleteBoardDialog(board.name, { archiving = null }) {
            archiving = null
            actions.archive(board.id)
        }
    }
}

@Composable
private fun BoardWorkspacePicker(
    visible: Boolean,
    state: BoardsUiState,
    actions: BoardsActions,
    onDismiss: () -> Unit,
) {
    if (visible && state.workspaceChoices != null) {
        val dismiss = {
            onDismiss()
            actions.closeWorkspaceChoices()
        }
        KanbanModalSheet("Choose workspace", dismiss) {
            WorkspaceChoiceContent(state.workspaceChoices, state.workspaceId, actions.workspaceChoices) { id ->
                actions.selectWorkspace(id)
                dismiss()
            }
        }
    } else {
        WorkspacePickerSheet(visible, state.workspaces, state.workspaceId, actions.selectWorkspace, onDismiss)
    }
}

@Composable
private fun WorkspaceContextCard(
    workspace: Workspace?,
    boardCount: Int?,
    onClick: () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clickable(role = Role.Button, onClick = onClick),
    ) {
        ListItem(
            headlineContent = { Text(workspace?.name ?: "Choose a workspace") },
            supportingContent = { Text(boardCount?.let { if (it == 1) "1 board" else "$it boards" } ?: "Board count unavailable") },
            leadingContent = { Icon(Icons.Outlined.Dashboard, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            trailingContent = { Icon(Icons.Outlined.ArrowDropDown, "Change workspace") },
        )
    }
}

@Composable
private fun BoardSearchField(
    value: String,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text("Search boards") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
@Suppress("LongParameterList")
private fun BoardsContent(
    state: BoardsUiState,
    onRefresh: () -> Unit,
    onOpenBoard: (Int, Int) -> Unit,
    onEdit: (BoardCatalogItem) -> Unit,
    onArchive: (BoardCatalogItem) -> Unit,
    onViewPlans: () -> Unit,
    onInspect: (BoardCatalogItem) -> Unit,
    onRememberViewport: (BoardCatalogViewport) -> Unit,
    onLoadMore: () -> Unit,
) {
    when (state.contentMode()) {
        BoardsContentMode.LOADING -> LoadingState("Loading boards")
        BoardsContentMode.ERROR ->
            InitialBoardErrorState(
                error = requireNotNull(state.error),
                onRetry = onRefresh,
                onViewPlans = onViewPlans,
            )
        BoardsContentMode.CHOOSE_WORKSPACE ->
            EmptyState("Choose a workspace", "Select a workspace before opening boards.")
        BoardsContentMode.NO_SEARCH_RESULTS -> EmptyState("No matching boards", "Try a different search.")
        BoardsContentMode.EMPTY -> EmptyState("No boards yet", "Create your first board.")
        BoardsContentMode.CONTENT ->
            BoardsLibraryContent(
                state,
                BoardLibraryCallbacks(
                    openBoard = onOpenBoard,
                    edit = onEdit,
                    archive = onArchive,
                    inspect = onInspect,
                    rememberViewport = onRememberViewport,
                    loadMore = onLoadMore,
                ),
            )
    }
}

@Composable
private fun WorkspacePickerSheet(
    visible: Boolean,
    workspaces: List<Workspace>,
    selectedId: Int?,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    KanbanModalSheet(
        title = "Workspace",
        supportingText = "Choose which workspace to show in Boards.",
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 640.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            workspaces.forEach { workspace ->
                ListItem(
                    headlineContent = { Text(workspace.name) },
                    supportingContent = { Text("${workspace.boardCount} boards · ${workspace.listCount} lists") },
                    trailingContent = { if (workspace.id == selectedId) Text("Selected", color = MaterialTheme.colorScheme.primary) },
                    modifier =
                        Modifier.clickable(role = Role.Button) {
                            onSelect(workspace.id)
                            onDismiss()
                        },
                )
            }
        }
    }
}

@Composable
private fun BoardEditorDialog(
    state: BoardEditorState,
    actions: BoardsActions,
    onViewPlans: () -> Unit,
) {
    if (!state.visible) return
    AlertDialog(
        onDismissRequest = actions.dismissEditor,
        title = { Text(if (state.isCreate) "Create board" else "Edit board") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.metadataPending) Text("Refresh board details before saving. Your draft is retained.")
                if (state.uncertainCreate) {
                    Text(
                        "The board may have been created. Close this editor and check the board list before creating another.",
                    )
                }
                OutlinedTextField(state.name, actions.updateName, label = { Text("Name") }, enabled = !state.submitting, singleLine = true)
                OutlinedTextField(
                    state.description,
                    actions.updateDescription,
                    label = { Text("Description") },
                    enabled = !state.submitting,
                    minLines = 2,
                )
                state.error?.let { error ->
                    OperationErrorMessage(
                        error,
                        OperationErrorActions(retry = actions.submitEditor, viewPlans = onViewPlans),
                    )
                    TextButton(onClick = actions.clearError) { Text("Dismiss notice") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = actions.submitEditor, enabled = state.canSubmit) {
                if (state.submitting) CircularProgressIndicator(strokeWidth = 2.dp) else Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = actions.dismissEditor, enabled = !state.submitting) { Text("Cancel") } },
    )
}

@Composable
private fun BoardsErrorEffect(
    error: AppError?,
    retryAction: BoardsRetryAction?,
    host: SnackbarHostState,
    callbacks: BoardsErrorCallbacks,
) {
    val latestCallbacks by rememberUpdatedState(callbacks)
    val commerceVisible = LocalCommerceVisible.current
    val hostedCatalog = LocalHostedCatalog.current
    LaunchedEffect(error, host, commerceVisible, hostedCatalog) {
        val capturedError = error ?: return@LaunchedEffect
        val capturedRetryAction = retryAction
        val capturedCallbacks = callbacks
        coordinateOperationErrorSnackbar(
            error = capturedError,
            hostedCatalog = hostedCatalog,
            showSnackbar = { presentation ->
                if (!commerceVisible && presentation.action == OperationErrorAction.VIEW_PLANS) {
                    host.showSnackbar("This feature is unavailable on this server.", withDismissAction = true)
                    false
                } else host.showSnackbar(
                    presentation.message,
                    presentation.actionLabel,
                    true,
                    SnackbarDuration.Long,
                ) == SnackbarResult.ActionPerformed
            },
            performAction = { action ->
                when (action) {
                    OperationErrorAction.RETRY -> performBoardsRetry(capturedRetryAction, capturedCallbacks.actions)
                    OperationErrorAction.VIEW_PLANS -> capturedCallbacks.navigation.viewPlans()
                }
            },
            onConsumed = { consumedError -> latestCallbacks.onConsumed(consumedError) },
        )
    }
}

private data class BoardsErrorCallbacks(
    val navigation: BoardsNavigationActions,
    val actions: BoardsActions,
    val onConsumed: (AppError) -> Unit,
)

private fun performBoardsRetry(
    retryAction: BoardsRetryAction?,
    actions: BoardsActions,
) {
    when (retryAction) {
        null,
        BoardsRetryAction.Refresh,
        -> actions.refresh()
        is BoardsRetryAction.SelectWorkspace -> actions.selectWorkspace(retryAction.workspaceId)
        is BoardsRetryAction.Archive -> actions.archive(retryAction.boardId)
    }
}
