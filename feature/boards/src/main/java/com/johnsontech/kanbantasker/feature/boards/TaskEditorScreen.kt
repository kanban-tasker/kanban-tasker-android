@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import com.johnsontech.kanbantasker.core.model.QualifiedTaskIdentity
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowSizePolicy
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowWidthClass
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("LongParameterList")
fun TaskEditorScreen(
    state: TaskEditorUiState,
    onBack: () -> Unit,
    onAction: (TaskEditorAction) -> Unit,
    onChooseAttachment: (() -> Unit)? = null,
    onOpenDownloadedAttachment: ((DownloadedAttachment) -> Unit)? = null,
    onShareDownloadedAttachment: ((DownloadedAttachment) -> Unit)? = null,
    onViewPlans: (() -> Unit)? = null,
    onTaskSaved: ((QualifiedTaskIdentity) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    TaskEditorEffects(
        state,
        onBack,
        onAction,
        onOpenDownloadedAttachment,
        onShareDownloadedAttachment,
        onTaskSaved,
    )
    BackHandler { onAction(TaskEditorAction.RequestClose) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val isCompact = AdaptiveWindowSizePolicy.widthClass(maxWidth) == AdaptiveWindowWidthClass.COMPACT
        Scaffold(
            topBar = {
                TaskEditorTopBar(
                    state = state,
                    showConfirmationActions = !isCompact,
                    onRequestClose = { onAction(TaskEditorAction.RequestClose) },
                    onAction = onAction,
                )
            },
            bottomBar = {
                if (isCompact) TaskEditorBottomActions(state, onAction)
            },
        ) { padding ->
            TaskEditorContent(
                state = state,
                actions =
                    TaskEditorContentActions(
                        dispatch = onAction,
                        chooseAttachment = onChooseAttachment,
                        viewPlans = onViewPlans,
                        requestDelete = { showDeleteConfirmation = true },
                    ),
                contentPadding = padding,
            )
        }
    }
    TaskTagSelectionSheet(state, onAction)
    TaskEditorCatalogSheet(state, onAction)
    ChecklistOrderSheet(state, onAction)
    TaskEditorExitConfirmationDialog(state, onAction)
    AllDayWorkBlockConfirmationDialog(state, onAction)
    TaskDeleteConfirmationDialog(
        visible = showDeleteConfirmation,
        lifecycleBusy = state.lifecycleBusy,
        onDismiss = { showDeleteConfirmation = false },
        onConfirm = {
            showDeleteConfirmation = false
            onAction(TaskEditorAction.DeleteTask)
        },
    )
}

@Composable
@Suppress("LongParameterList")
private fun TaskEditorEffects(
    state: TaskEditorUiState,
    onBack: () -> Unit,
    onAction: (TaskEditorAction) -> Unit,
    onOpenDownloadedAttachment: ((DownloadedAttachment) -> Unit)?,
    onShareDownloadedAttachment: ((DownloadedAttachment) -> Unit)?,
    onTaskSaved: ((QualifiedTaskIdentity) -> Unit)?,
) {
    SavedTaskEffect(state.saved, state.savedTaskIdentity, onBack, onAction, onTaskSaved)
    DownloadedAttachmentEffect(
        state.downloadedAttachment,
        state.downloadedAttachmentDisposition,
        onOpenDownloadedAttachment,
        onShareDownloadedAttachment,
        onAction,
    )
    CloseRequestedEffect(state.closeRequested, onBack, onAction)
}

@Composable
private fun SavedTaskEffect(
    saved: Boolean,
    identity: QualifiedTaskIdentity?,
    onBack: () -> Unit,
    onAction: (TaskEditorAction) -> Unit,
    onTaskSaved: ((QualifiedTaskIdentity) -> Unit)?,
) {
    LaunchedEffect(saved, identity) {
        if (saved) {
            onAction(TaskEditorAction.SavedHandled)
            if (identity != null && onTaskSaved != null) {
                onTaskSaved(identity)
            } else {
                onBack()
            }
        }
    }
}

@Composable
private fun CloseRequestedEffect(
    closeRequested: Boolean,
    onBack: () -> Unit,
    onAction: (TaskEditorAction) -> Unit,
) {
    LaunchedEffect(closeRequested) {
        if (closeRequested) {
            onAction(TaskEditorAction.CloseHandled)
            onBack()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskEditorTopBar(
    state: TaskEditorUiState,
    showConfirmationActions: Boolean,
    onRequestClose: () -> Unit,
    onAction: (TaskEditorAction) -> Unit,
) {
    TopAppBar(
        title = { Text(if (state.isExisting) "Edit task" else "New task") },
        navigationIcon = {
            IconButton(onClick = onRequestClose, enabled = !state.saving && !state.lifecycleBusy) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
            }
        },
        actions = {
            if (showConfirmationActions) {
                TextButton(
                    onClick = onRequestClose,
                    enabled = !state.saving && !state.lifecycleBusy,
                ) { Text("Cancel") }
                Button(
                    onClick = { onAction(TaskEditorAction.Save) },
                    enabled = state.canSave,
                    modifier = Modifier.padding(end = 8.dp),
                ) { Text(saveLabel(state.saving)) }
            }
        },
    )
}

@Composable
private fun TaskEditorBottomActions(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    Surface(shadowElevation = 6.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = { onAction(TaskEditorAction.RequestClose) },
                enabled = !state.saving && !state.lifecycleBusy,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Cancel") }
            Button(
                onClick = { onAction(TaskEditorAction.Save) },
                enabled = state.canSave,
                modifier =
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
            ) { Text(saveLabel(state.saving)) }
        }
    }
}

private fun saveLabel(saving: Boolean): String = if (saving) "Saving…" else "Save task"

@Composable
private fun TaskEditorContent(
    state: TaskEditorUiState,
    actions: TaskEditorContentActions,
    contentPadding: PaddingValues,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TaskEditorMessages(state.failure, state.operationMessage, actions.dispatch, actions.viewPlans)
        if (state.saveUncertain && !state.saving) {
            Text("The last save could not be confirmed. Review the task before discarding this draft or starting another save.")
        }
        if (state.childWriteUncertain && !state.auxiliaryBusy) {
            Text("The last checklist or comment change could not be confirmed. Review the server state before starting another change.")
        }
        DetailsSection(state, actions.dispatch)
        LocationAndPrioritySection(state, actions.dispatch)
        ScheduleSection(state, actions.dispatch)
        TagsSection(state, actions.dispatch)
        ExistingTaskSections(state, actions.dispatch, actions.chooseAttachment, actions.requestDelete)
    }
}

private data class TaskEditorContentActions(
    val dispatch: (TaskEditorAction) -> Unit,
    val chooseAttachment: (() -> Unit)?,
    val viewPlans: (() -> Unit)?,
    val requestDelete: () -> Unit,
)

@Composable
private fun TaskEditorMessages(
    failure: AppError?,
    operationMessage: String?,
    onAction: (TaskEditorAction) -> Unit,
    onViewPlans: (() -> Unit)?,
) {
    failure?.let { error ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            OperationErrorBanner(
                error = error,
                actions =
                    OperationErrorActions(
                        retry = { onAction(TaskEditorAction.RetryFailure) },
                        viewPlans = { onViewPlans?.invoke() },
                    ),
            )
            TextButton(onClick = { onAction(TaskEditorAction.ClearError) }) { Text("Dismiss") }
        }
    }
    operationMessage?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun ExistingTaskSections(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
    onChooseAttachment: (() -> Unit)?,
    onRequestDelete: () -> Unit,
) {
    if (state.isExisting) {
        ChecklistSection(state, onAction)
        AttachmentSection(state, onAction, onChooseAttachment)
        TaskListInteropSection(state, onAction)
        TaskLifecycleSection(state, onAction, onRequestDelete)
        ActivitySection(state, onAction)
    } else {
        EditorSection("Activity") {
            Text(
                "Comments and activity become available after the task is saved.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AllDayWorkBlockConfirmationDialog(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    if (!state.allDayWorkBlockConfirmationVisible) return
    AlertDialog(
        onDismissRequest = { onAction(TaskEditorAction.CancelDueAllDay) },
        title = { Text("Clear this work block?") },
        text = {
            Text("An all-day due date cannot keep start and end times. Continue to clear the existing work block?")
        },
        confirmButton = {
            TextButton(onClick = { onAction(TaskEditorAction.ConfirmDueAllDay) }) { Text("Clear and continue") }
        },
        dismissButton = {
            TextButton(onClick = { onAction(TaskEditorAction.CancelDueAllDay) }) { Text("Cancel") }
        },
    )
}

@Composable
private fun TaskEditorExitConfirmationDialog(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    if (!state.exitConfirmationVisible) return
    AlertDialog(
        onDismissRequest = { onAction(TaskEditorAction.KeepEditing) },
        title = { Text("Discard your changes?") },
        text = {
            Text(
                if (state.hasUnsubmittedAuxiliaryDraft) {
                    "You have an unfinished checklist or comment draft. Keep editing to submit it, or discard your changes."
                } else {
                    "Your task changes have not been saved."
                },
            )
        },
        confirmButton = {
            Row {
                if (state.canSaveFromExitConfirmation) {
                    TextButton(onClick = { onAction(TaskEditorAction.Save) }) { Text("Save") }
                }
                TextButton(onClick = { onAction(TaskEditorAction.DiscardAndClose) }) {
                    Text("Discard changes", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { onAction(TaskEditorAction.KeepEditing) }) { Text("Keep editing") }
        },
    )
}

@Composable
private fun TaskDeleteConfirmationDialog(
    visible: Boolean,
    lifecycleBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    if (!visible) return
    AlertDialog(
        onDismissRequest = { if (!lifecycleBusy) onDismiss() },
        title = { Text("Delete this task?") },
        text = { Text("This permanently deletes the task and cannot be undone.") },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !lifecycleBusy) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !lifecycleBusy) { Text("Cancel") }
        },
    )
}
