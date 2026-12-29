@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.workspaces

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.WorkspaceDeletionImpact
import com.johnsontech.kanbantasker.core.model.WorkspaceExportJob
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage

@Composable
internal fun WorkspaceDeletionDialog(
    impact: WorkspaceDeletionImpact,
    confirmation: String,
    mutating: Boolean,
    error: AppError?,
    actions: WorkspaceDeletionDialogActions,
) {
    AlertDialog(
        onDismissRequest = { if (!mutating) actions.dismiss() },
        title = { Text("Permanently delete ${impact.workspaceName}?") },
        text = { WorkspaceDeletionContent(impact, confirmation, mutating, error, actions.changeConfirmation) },
        confirmButton = {
            TextButton(
                onClick = actions.confirm,
                enabled = !mutating && confirmation == impact.workspaceName,
            ) { Text("Delete permanently", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = actions.dismiss, enabled = !mutating) { Text("Cancel") }
        },
    )
}

@Composable
private fun WorkspaceDeletionContent(
    impact: WorkspaceDeletionImpact,
    confirmation: String,
    mutating: Boolean,
    error: AppError?,
    onConfirmationChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "This permanently deletes ${impact.boardCount} boards, ${impact.taskCount} tasks, " +
                "${impact.listCount} lists, ${impact.listItemCount} list items, and " +
                "${impact.attachmentCount} attachments. This cannot be undone.",
        )
        OutlinedTextField(
            value = confirmation,
            onValueChange = onConfirmationChange,
            label = { Text("Type ${impact.workspaceName} exactly") },
            singleLine = true,
            enabled = !mutating,
        )
        error?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
        if (mutating) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
internal fun WorkspaceExportDialog(
    job: WorkspaceExportJob,
    mutating: Boolean,
    error: AppError?,
    actions: WorkspaceExportDialogActions,
) {
    val presentation = exportDialogPresentation(job.status, mutating)
    AlertDialog(
        onDismissRequest = { if (presentation.dismissEnabled) actions.dismiss() },
        title = { Text("Download workspace ZIP") },
        text = { WorkspaceExportContent(job, presentation.showProgress, error) },
        confirmButton = { WorkspaceExportPrimaryButton(presentation.primaryAction, mutating, actions) },
        dismissButton = {
            if (presentation.showDismissButton) TextButton(onClick = actions.dismiss) { Text("Close") }
        },
    )
}

@Composable
private fun WorkspaceExportContent(
    job: WorkspaceExportJob,
    showProgress: Boolean,
    error: AppError?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(exportStatusMessage(job))
        if (showProgress) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun WorkspaceExportPrimaryButton(
    action: WorkspaceExportPrimaryAction,
    mutating: Boolean,
    actions: WorkspaceExportDialogActions,
) {
    when (action) {
        WorkspaceExportPrimaryAction.DOWNLOAD ->
            TextButton(onClick = actions.download, enabled = !mutating) { Text("Download ZIP") }
        WorkspaceExportPrimaryAction.CANCEL ->
            TextButton(onClick = actions.cancel, enabled = !mutating) { Text("Cancel export") }
        WorkspaceExportPrimaryAction.CLOSE ->
            TextButton(onClick = actions.dismiss) { Text("Close") }
    }
}

@Composable
internal fun WorkspaceEditorDialog(
    editor: WorkspaceEditorState,
    actions: WorkspaceEditorDialogActions,
) {
    AlertDialog(
        onDismissRequest = { if (!editor.submitting) actions.dismiss() },
        title = { Text(if (editor.workspaceId == null) "Create workspace" else "Edit workspace") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = editor.draft.name,
                    onValueChange = actions.setName,
                    label = { Text("Name") },
                    singleLine = true,
                    enabled = !editor.submitting,
                )
                OutlinedTextField(
                    value = editor.draft.description,
                    onValueChange = actions.setDescription,
                    label = { Text("Description") },
                    minLines = 2,
                    enabled = !editor.submitting,
                )
                editor.failure?.let {
                    OperationErrorMessage(
                        error = it,
                        actions =
                            OperationErrorActions(
                                retry = actions.retry,
                                viewPlans = actions.viewPlans,
                            ),
                    )
                    TextButton(onClick = actions.dismissFailure) { Text("Dismiss notice") }
                }
                if (editor.submitting) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                onClick = actions.save,
                enabled = editor.draft.name.isNotBlank() && !editor.submitting,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = actions.dismiss, enabled = !editor.submitting) { Text("Cancel") } },
    )
}

internal data class WorkspaceDeletionDialogActions(
    val changeConfirmation: (String) -> Unit,
    val confirm: () -> Unit,
    val dismiss: () -> Unit,
)

internal data class WorkspaceEditorDialogActions(
    val setName: (String) -> Unit,
    val setDescription: (String) -> Unit,
    val dismiss: () -> Unit,
    val dismissFailure: () -> Unit,
    val viewPlans: () -> Unit,
    val save: () -> Unit,
    val retry: () -> Unit,
)

internal data class WorkspaceExportDialogActions(
    val download: () -> Unit,
    val cancel: () -> Unit,
    val dismiss: () -> Unit,
)

private data class WorkspaceExportDialogPresentation(
    val dismissEnabled: Boolean,
    val showProgress: Boolean,
    val primaryAction: WorkspaceExportPrimaryAction,
    val showDismissButton: Boolean,
)

private enum class WorkspaceExportPrimaryAction {
    DOWNLOAD,
    CANCEL,
    CLOSE,
}

private fun exportDialogPresentation(
    status: String,
    mutating: Boolean,
): WorkspaceExportDialogPresentation {
    val normalizedStatus = status.lowercase()
    val active = normalizedStatus == "queued" || normalizedStatus == "processing"
    val primaryAction =
        when {
            normalizedStatus == "completed" -> WorkspaceExportPrimaryAction.DOWNLOAD
            active -> WorkspaceExportPrimaryAction.CANCEL
            else -> WorkspaceExportPrimaryAction.CLOSE
        }
    return WorkspaceExportDialogPresentation(
        dismissEnabled = !active && !mutating,
        showProgress = active || mutating,
        primaryAction = primaryAction,
        showDismissButton = normalizedStatus == "completed",
    )
}

private fun exportStatusMessage(job: WorkspaceExportJob): String =
    when (job.status.lowercase()) {
        "queued" -> "Your export is queued."
        "processing" -> "Your workspace and attachments are being packaged."
        "completed" ->
            "Your ZIP is ready (${formatBytes(job.sizeBytes)}). After downloading, extract it and open Start here.html."
        "failed" -> job.errorMessage ?: "The workspace export failed. Try again."
        "canceled" -> "The workspace export was canceled."
        "expired" -> "The workspace export expired. Create a new export."
        else -> "Export status: ${job.status}"
    }

private fun formatBytes(value: Long): String =
    when {
        value >= 1_048_576 -> "${value / 1_048_576} MB"
        value >= 1_024 -> "${value / 1_024} KB"
        else -> "$value bytes"
    }
