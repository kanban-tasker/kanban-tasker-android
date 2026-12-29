@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.workspaces

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorSnackbarEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspacesScreen(
    state: WorkspacesUiState,
    actions: WorkspaceActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    errorActions: OperationErrorActions = OperationErrorActions(retry = actions.refresh, viewPlans = {}),
) {
    val snackbarHost = remember { SnackbarHostState() }
    val loadedError = state.error.takeIf { state.items.isNotEmpty() && state.exportJob == null && state.deletionImpact == null }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("workspaces-header"),
                title = { Text("Workspaces") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = actions.editor.openCreate,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Create workspace")
            }
        },
    ) { padding ->
        WorkspacesContent(
            state = state,
            actions = actions,
            contentPadding = padding,
            onEdit = actions.editor.openEdit,
            errorActions = errorActions,
        )
    }
    WorkspaceOverlays(
        state = state,
        actions = actions,
        errorActions = errorActions,
    )
    OperationErrorSnackbarEffect(
        error = loadedError,
        hostState = snackbarHost,
        actions = errorActions,
        onConsumed = { captured -> if (state.error === captured) actions.clearError() },
    )
    ExportDownloadEffect(state, actions)
}

data class WorkspaceActions(
    val refresh: () -> Unit,
    val select: (Int) -> Unit,
    val editor: WorkspaceEditorActions,
    val archive: (Int) -> Unit,
    val restore: (Int) -> Unit,
    val export: (Int) -> Unit,
    val requestExportDownload: () -> Unit,
    val cancelExport: () -> Unit,
    val dismissExport: () -> Unit,
    val openExportDownload: (String) -> Unit,
    val consumeExportDownload: () -> Unit,
    val requestPermanentDeletion: (Int) -> Unit,
    val setDeletionConfirmation: (String) -> Unit,
    val confirmPermanentDeletion: () -> Unit,
    val dismissPermanentDeletion: () -> Unit,
    val clearError: () -> Unit,
    val search: (String) -> Unit = {},
    val loadMore: () -> Unit = {},
    val startOfList: () -> Unit = {},
    val rememberViewport: (WorkspaceViewport) -> Unit = {},
    val loadEarlier: () -> Unit = {},
    val observe: (com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceViewport) -> Unit = {},
)

data class WorkspaceEditorActions(
    val openCreate: () -> Unit,
    val openEdit: (Workspace) -> Unit,
    val setName: (String) -> Unit,
    val setDescription: (String) -> Unit,
    val save: () -> Unit,
    val retry: () -> Unit,
    val dismiss: () -> Unit,
)

@Composable
private fun WorkspaceOverlays(
    state: WorkspacesUiState,
    actions: WorkspaceActions,
    errorActions: OperationErrorActions,
) {
    state.editor?.let { editor ->
        WorkspaceEditorDialog(
            editor = editor,
            actions =
                WorkspaceEditorDialogActions(
                    setName = actions.editor.setName,
                    setDescription = actions.editor.setDescription,
                    dismiss = actions.editor.dismiss,
                    dismissFailure = actions.clearError,
                    viewPlans = errorActions.viewPlans,
                    save = actions.editor.save,
                    retry = actions.editor.retry,
                ),
        )
    }
    state.exportJob?.let { job ->
        WorkspaceExportDialog(
            job = job,
            mutating = state.mutating,
            error = state.error,
            actions =
                WorkspaceExportDialogActions(
                    download = actions.requestExportDownload,
                    cancel = actions.cancelExport,
                    dismiss = actions.dismissExport,
                ),
        )
    }
    state.deletionImpact?.let { impact ->
        WorkspaceDeletionDialog(
            impact = impact,
            confirmation = state.deletionConfirmation,
            mutating = state.mutating,
            error = state.error,
            actions =
                WorkspaceDeletionDialogActions(
                    changeConfirmation = actions.setDeletionConfirmation,
                    confirm = actions.confirmPermanentDeletion,
                    dismiss = actions.dismissPermanentDeletion,
                ),
        )
    }
}

@Composable
private fun ExportDownloadEffect(
    state: WorkspacesUiState,
    actions: WorkspaceActions,
) {
    LaunchedEffect(state.exportDownloadLink?.url) {
        state.exportDownloadLink?.url?.let { url ->
            actions.openExportDownload(url)
            actions.consumeExportDownload()
        }
    }
}
