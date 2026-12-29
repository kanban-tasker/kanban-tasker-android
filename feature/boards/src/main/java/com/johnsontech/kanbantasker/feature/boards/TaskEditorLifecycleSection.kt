@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun TaskListInteropSection(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) = EditorSection("List copy and interoperability") {
    TaskEditorListCopyPicker(state, onAction)
}

@Composable
internal fun TaskLifecycleSection(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
    onRequestDelete: () -> Unit,
) = EditorSection("Archive and delete") {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(state.archived, role = Role.Switch) {
            onAction(TaskEditorAction.ChangeArchived(it))
        },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Archived")
        Switch(
            checked = state.archived,
            onCheckedChange = null,
        )
    }
    Button(
        onClick = onRequestDelete,
        enabled = !state.lifecycleBusy,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Delete task") }
}
