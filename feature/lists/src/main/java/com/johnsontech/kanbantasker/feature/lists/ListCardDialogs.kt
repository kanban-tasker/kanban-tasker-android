@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage

internal sealed interface ListCardDialogState {
    val completionVersionAtOpen: Long

    data object None : ListCardDialogState {
        override val completionVersionAtOpen: Long = 0
    }

    data class DeleteList(
        override val completionVersionAtOpen: Long,
    ) : ListCardDialogState
}

internal data class ListCardDialogController(
    val state: ListCardDialogState,
    val dismiss: () -> Unit,
    val errorActions: OperationErrorActions,
)

@Composable
internal fun ListCardDialogs(
    list: TaskList,
    uiState: ListsUiState,
    actions: ListActions,
    controller: ListCardDialogController,
) {
    val completionVersion = controller.state.currentCompletionVersion(uiState)
    LaunchedEffect(controller.state, completionVersion) {
        if (controller.state !is ListCardDialogState.None &&
            completionVersion != controller.state.completionVersionAtOpen
        ) {
            controller.dismiss()
        }
    }
    when (controller.state) {
        ListCardDialogState.None -> Unit
        is ListCardDialogState.DeleteList -> DeleteListDialogHost(list, uiState, actions, controller)
    }
}

@Composable
private fun DeleteListDialogHost(
    list: TaskList,
    state: ListsUiState,
    actions: ListActions,
    controller: ListCardDialogController,
) {
    DeleteListDialog(
        list = list,
        saving = state.mutating,
        error = null,
        actions =
            DeleteListDialogActions(
                dismiss = { if (!state.mutating) controller.dismiss() },
                viewPlans = controller.errorActions.viewPlans,
                confirm = { actions.archiveList(list.id) },
            ),
    )
}

@Composable
private fun DeleteListDialog(
    list: TaskList,
    saving: Boolean,
    error: AppError?,
    actions: DeleteListDialogActions,
) {
    AlertDialog(
        onDismissRequest = { if (!saving) actions.dismiss() },
        title = { Text("Archive ${list.name}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("This archives the list and its items so they no longer appear in active lists.")
                error?.let {
                    OperationErrorMessage(
                        error = it,
                        actions = OperationErrorActions(retry = actions.confirm, viewPlans = actions.viewPlans),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = actions.confirm, enabled = !saving) { Text("Archive") } },
        dismissButton = { TextButton(onClick = actions.dismiss, enabled = !saving) { Text("Cancel") } },
    )
}

private fun ListCardDialogState.currentCompletionVersion(state: ListsUiState): Long =
    when (this) {
        ListCardDialogState.None -> 0
        is ListCardDialogState.DeleteList -> state.listDeleteCompletionVersion
    }

private data class DeleteListDialogActions(
    val dismiss: () -> Unit,
    val viewPlans: () -> Unit,
    val confirm: () -> Unit,
)
