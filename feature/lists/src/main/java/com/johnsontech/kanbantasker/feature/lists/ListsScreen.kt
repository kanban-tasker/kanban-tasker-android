@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import com.johnsontech.kanbantasker.core.ui.EmptyState
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner
import com.johnsontech.kanbantasker.core.ui.OperationErrorSnackbarEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListsScreen(
    state: ListsUiState,
    actions: ListActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    errorActions: OperationErrorActions = OperationErrorActions(retry = actions.refresh, viewPlans = {}),
) {
    val snackbarHost = remember { SnackbarHostState() }
    val loadedError =
        state.error.takeIf {
            state.lists.isNotEmpty() ||
                state.paging
                    ?.catalog
                    ?.items
                    ?.isNotEmpty() == true
        }
    Scaffold(
        modifier,
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            ListsTopBar(
                onBack = onBack,
                onRefresh = actions.refresh,
                canRefresh = state.workspaceId != null && !state.refreshing && !state.mutating,
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = actions.listEditor.openCreate,
            ) { Icon(Icons.Outlined.Add, "New list") }
        },
    ) { padding ->
        ListsBody(
            state = state,
            actions = actions,
            padding = padding,
            callbacks =
                ListsContentCallbacks(
                    editList = actions.listEditor.openEdit,
                    errorActions = errorActions,
                ),
        )
    }
    ListEditorOverlay(state.listEditor, actions.listEditor, actions.clearError, errorActions)
    ListItemEditorOverlay(state.itemEditor, actions.itemEditor, actions.clearError, errorActions)
    ListConversionOverlay(state, actions.conversion, errorActions)
    OperationErrorSnackbarEffect(
        error = loadedError,
        hostState = snackbarHost,
        actions = errorActions,
        onConsumed = { captured -> if (state.error === captured) actions.clearError() },
    )
}

@Composable
private fun ListConversionOverlay(
    state: ListsUiState,
    actions: ListConversionActions,
    errorActions: OperationErrorActions,
) {
    val editor = state.conversionEditor ?: return
    if (editor.owner != null) {
        OwnedListConversionDialog(editor, actions, errorActions.viewPlans)
        return
    }
    ConvertListItemDialog(
        editor = editor,
        boards = state.boards,
        actions =
            ConvertListItemDialogActions(
                dismiss = actions.dismiss,
                viewPlans = errorActions.viewPlans,
                selectBoard = actions.selectBoard,
                selectColumn = actions.selectColumn,
                convert = actions.submit,
                retry = actions.retry,
            ),
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ListsBody(
    state: ListsUiState,
    actions: ListActions,
    padding: PaddingValues,
    callbacks: ListsContentCallbacks,
) {
    Column(Modifier.fillMaxSize().padding(padding)) {
        if (state.editorLoading) LinearProgressIndicator()
        ListsFilters(state, actions)
        PullToRefreshBox(
            isRefreshing = state.refreshing || state.paging?.catalog?.loading == true,
            onRefresh = actions.refresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            if (state.paging != null) PagedListsResults(state, actions, callbacks.errorActions) else ListsResults(state, actions, callbacks)
        }
    }
}

@Composable
private fun ListsFilters(
    state: ListsUiState,
    actions: ListActions,
) {
    Row(
        Modifier.padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            state.query,
            actions.setQuery,
            Modifier.weight(1f),
            label = { Text("Search") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true,
        )
        FilterChip(state.showCompleted, actions.toggleCompletedFilter, { Text("Show completed") })
    }
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ListGrouping.entries.forEach { grouping ->
            FilterChip(
                selected = state.grouping == grouping,
                onClick = { actions.setGrouping(grouping) },
                label = { Text(grouping.label) },
            )
        }
    }
}

private val ListGrouping.label: String
    get() =
        when (this) {
            ListGrouping.MANUAL -> "Manual"
            ListGrouping.DUE_DATE -> "Due date"
            ListGrouping.TAG -> "Tags"
        }

@Composable
private fun ListsResults(
    state: ListsUiState,
    actions: ListActions,
    callbacks: ListsContentCallbacks,
) {
    // Keep every state scrollable so an empty or failed initial load can also be pulled to refresh.
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            state.loading && state.lists.isEmpty() -> item { LoadingState("Loading lists", Modifier.fillParentMaxSize()) }
            state.error != null && state.lists.isEmpty() ->
                item {
                    Box(Modifier.fillParentMaxSize()) {
                        OperationErrorBanner(state.error, callbacks.errorActions, Modifier.testTag("lists-load-error"))
                    }
                }
            state.lists.isEmpty() ->
                item { EmptyState("No lists", "Create a list for fast personal checklists.", Modifier.fillParentMaxSize()) }
            else -> {
                items(state.lists, key = TaskList::id) { list ->
                    ListCard(list, state, actions, { callbacks.editList(list) }, callbacks.errorActions)
                }
            }
        }
    }
}

@Composable
private fun ListEditorOverlay(
    editor: ListEditorState?,
    actions: ListEditorActions,
    dismissFailure: () -> Unit,
    errorActions: OperationErrorActions,
) {
    editor ?: return
    ListEditorDialog(
        editor = editor,
        actions =
            ListEditorDialogActions(
                changeDraft = actions.changeDraft,
                dismiss = actions.dismiss,
                dismissFailure = dismissFailure,
                viewPlans = errorActions.viewPlans,
                save = actions.save,
                retry = actions.retry,
            ),
    )
}

@Composable
private fun ListItemEditorOverlay(
    editor: ListItemEditorState?,
    actions: ListItemEditorActions,
    dismissFailure: () -> Unit,
    errorActions: OperationErrorActions,
) {
    editor ?: return
    ListItemEditorDialog(
        editor = editor,
        actions =
            ListItemEditorDialogActions(
                changeDraft = actions.changeDraft,
                dismiss = actions.dismiss,
                dismissFailure = dismissFailure,
                viewPlans = errorActions.viewPlans,
                save = actions.save,
                retry = actions.retry,
            ),
    )
}

private data class ListsContentCallbacks(
    val editList: (TaskList) -> Unit,
    val errorActions: OperationErrorActions,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListsTopBar(
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    canRefresh: Boolean,
) {
    TopAppBar(
        title = { Text("Lists") },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
        },
        actions = {
            IconButton(onClick = onRefresh, enabled = canRefresh) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh lists")
            }
        },
    )
}

data class ListActions(
    val refresh: () -> Unit,
    val setQuery: (String) -> Unit,
    val toggleCompletedFilter: () -> Unit,
    val setGrouping: (ListGrouping) -> Unit,
    val listEditor: ListEditorActions,
    val itemEditor: ListItemEditorActions,
    val conversion: ListConversionActions,
    val archiveList: (Int) -> Unit,
    val toggleItem: (Int, Int) -> Unit,
    val archiveItem: (Int, Int) -> Unit,
    val moveItem: (Int, Int, Int) -> Unit,
    val clearError: () -> Unit,
    val paging: (ListPagedAction) -> Unit = {},
)

data class ListConversionActions(
    val open: (Int, TaskListItem) -> Unit,
    val selectBoard: (Int) -> Unit,
    val selectColumn: (String) -> Unit,
    val submit: () -> Unit,
    val retry: () -> Unit,
    val dismiss: () -> Unit,
    val showBoards: () -> Unit = {},
    val showColumns: () -> Unit = {},
    val hidePicker: () -> Unit = {},
    val selectColumnId: (Int) -> Unit = {},
    val boardChoices: com.johnsontech.kanbantasker.core.ui.BoardChoiceActions =
        com.johnsontech.kanbantasker.core.ui
            .BoardChoiceActions(),
    val columnChoices: com.johnsontech.kanbantasker.core.ui.ColumnChoiceActions =
        com.johnsontech.kanbantasker.core.ui
            .ColumnChoiceActions(),
)

data class ListEditorActions(
    val openCreate: () -> Unit,
    val openEdit: (TaskList) -> Unit,
    val changeDraft: (TaskListDraft) -> Unit,
    val save: () -> Unit,
    val retry: () -> Unit,
    val dismiss: () -> Unit,
)

data class ListItemEditorActions(
    val openCreate: (Int) -> Unit,
    val openEdit: (TaskListItem) -> Unit,
    val changeDraft: (TaskListItemDraft) -> Unit,
    val save: () -> Unit,
    val retry: () -> Unit,
    val dismiss: () -> Unit,
)
