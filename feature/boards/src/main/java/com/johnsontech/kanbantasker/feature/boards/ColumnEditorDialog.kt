@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage

@Composable
@Suppress("LongParameterList")
internal fun ColumnEditorDialog(
    state: BoardColumnEditorState,
    readReady: Boolean,
    onNameChange: (String) -> Unit,
    onWipLimitChange: (String) -> Unit,
    onCompletedChange: (Boolean) -> Unit,
    onArchiveChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onViewPlans: () -> Unit,
    onDismissError: () -> Unit,
    onRefresh: () -> Unit,
) {
    if (!state.visible) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (state.isCreate) "Add column" else "Edit column") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = onNameChange,
                    label = { Text("Name") },
                    singleLine = true,
                    enabled = !state.submitting,
                )
                OutlinedTextField(
                    value = state.wipLimit,
                    onValueChange = onWipLimitChange,
                    label = { Text("WIP limit (0 is unlimited)") },
                    singleLine = true,
                    enabled = !state.submitting,
                )
                ColumnOption("Completed column", state.completed, !state.submitting, onCompletedChange)
                ColumnOption("Archive column", state.archive, !state.submitting, onArchiveChange)
                if (state.confirmationRequired) {
                    Text("Creation could not be confirmed. Refresh and check the board before adding this column again.")
                    TextButton(onClick = onRefresh) { Text("Refresh board") }
                }
                state.error?.let {
                    OperationErrorMessage(it, OperationErrorActions(retry = onRefresh, viewPlans = onViewPlans))
                    TextButton(onClick = onDismissError) { Text("Dismiss notice") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = state.canSubmit && readReady) {
                if (state.submitting) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                } else {
                    Text("Save")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !state.submitting) { Text("Cancel") } },
    )
}

@Composable
private fun ColumnOption(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(
                min = 48.dp,
            ).toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label)
    }
}
