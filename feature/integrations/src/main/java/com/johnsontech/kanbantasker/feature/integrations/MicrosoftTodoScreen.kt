@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.feature.integrations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner
import com.johnsontech.kanbantasker.core.ui.OperationErrorSnackbarEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MicrosoftTodoScreen(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onViewPlans: () -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val loadedError = state.error.takeIf { state.status != null }
    OperationErrorSnackbarEffect(
        error = loadedError,
        hostState = snackbarHostState,
        actions = OperationErrorActions(retry = actions.retry, viewPlans = onViewPlans),
        onConsumed = { captured -> if (state.error === captured) actions.dismissError() },
    )
    MicrosoftTodoSheets(state, actions, onViewPlans)
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { MicrosoftTodoTopBar(state, actions, onBack) },
    ) { padding ->
        when {
            state.loading -> LoadingState("Checking Microsoft To Do", Modifier.padding(padding))
            state.error != null && state.status == null ->
                TodoInitialError(state.error, actions, onViewPlans, Modifier.padding(padding))
            state.status?.isConnected != true ->
                DisconnectedContent(
                    message = state.status?.message,
                    actions = actions,
                    modifier = Modifier.padding(padding),
                )
            else ->
                MicrosoftTodoBrowseContent(
                    state = state,
                    actions = actions,
                    modifier = Modifier.padding(padding),
                )
        }
    }
}

data class MicrosoftTodoActions(
    val refreshStatus: () -> Unit,
    val connect: (() -> Unit)?,
    val disconnect: () -> Unit,
    val refreshTasks: () -> Unit,
    val toggleSelection: (String, String) -> Unit,
    val setCompletion: (String, String, Boolean) -> Unit,
    val importDestination: (MicrosoftTodoImportDestinationAction) -> Unit,
    val requestSingleImport: (String, String) -> Unit,
    val requestSelectedImport: () -> Unit,
    val confirmImport: () -> Unit,
    val dismissImportSheet: () -> Unit,
    val selectList: (String?) -> Unit = {},
    val updateSearch: (String) -> Unit = {},
    val toggleToday: () -> Unit = {},
    val toggleImportant: () -> Unit = {},
    val togglePlanned: () -> Unit = {},
    val toggleShowCompleted: () -> Unit = {},
    val resetFilters: () -> Unit = {},
    val openListPicker: () -> Unit = {},
    val dismissListPicker: () -> Unit = {},
    val updateListPickerSearch: (String) -> Unit = {},
    val openFilterSheet: () -> Unit = {},
    val dismissFilterSheet: () -> Unit = {},
    val openConnectionSheet: () -> Unit = {},
    val dismissConnectionSheet: () -> Unit = {},
    val enterSelectionMode: () -> Unit = {},
    val exitSelectionMode: () -> Unit = {},
    val selectAllVisible: () -> Unit = {},
    val clearSelection: () -> Unit = {},
    val showDetails: (String, String) -> Unit = { _, _ -> },
    val dismissDetails: () -> Unit = {},
    val retry: () -> Unit = {},
    val dismissError: () -> Unit = {},
    val retryImportDestination: () -> Unit = {},
    val dismissImportDestinationError: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MicrosoftTodoTopBar(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
    onBack: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Text(
                if (state.selectionMode) "${state.selected.size} selected" else "Microsoft To Do (Beta)",
            )
        },
        navigationIcon = {
            IconButton(onClick = if (state.selectionMode) actions.exitSelectionMode else onBack) {
                Icon(
                    if (state.selectionMode) Icons.Outlined.Clear else Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = if (state.selectionMode) "Cancel selection" else "Back",
                )
            }
        },
        actions = {
            if (state.status?.isConnected == true) {
                if (state.selectionMode) {
                    IconButton(onClick = actions.selectAllVisible) {
                        Icon(Icons.Outlined.CheckBox, contentDescription = "Select all visible tasks")
                    }
                    IconButton(onClick = actions.clearSelection, enabled = state.selected.isNotEmpty()) {
                        Icon(Icons.Outlined.Clear, contentDescription = "Clear selection")
                    }
                    IconButton(onClick = actions.requestSelectedImport, enabled = state.selected.isNotEmpty()) {
                        Icon(Icons.Outlined.Download, contentDescription = "Import selected tasks")
                    }
                } else {
                    IconButton(onClick = actions.refreshTasks) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Microsoft To Do")
                    }
                    IconButton(onClick = actions.enterSelectionMode) {
                        Icon(Icons.Outlined.CheckBox, contentDescription = "Select tasks for import")
                    }
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("Manage connection") },
                            onClick = {
                                menuExpanded = false
                                actions.openConnectionSheet()
                            },
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun DisconnectedContent(
    message: String?,
    actions: MicrosoftTodoActions,
    modifier: Modifier,
) {
    Column(modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Outlined.CloudSync, contentDescription = null)
        Text("Connect Microsoft To Do", style = MaterialTheme.typography.headlineSmall)
        Text(message ?: "Import To Do items as independent Kanban Tasker copies.")
        if (actions.connect != null) {
            Button(onClick = actions.connect) { Text("Connect") }
        } else {
            Text("Connecting Microsoft To Do requires a verified app link for this server on Android 12 or later.")
            Button(onClick = actions.refreshStatus) { Text("Refresh connection status") }
        }
    }
}

@Composable
private fun TodoInitialError(
    error: AppError,
    actions: MicrosoftTodoActions,
    onViewPlans: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        OperationErrorBanner(
            error = error,
            actions = OperationErrorActions(retry = actions.retry, viewPlans = onViewPlans),
        )
    }
}
