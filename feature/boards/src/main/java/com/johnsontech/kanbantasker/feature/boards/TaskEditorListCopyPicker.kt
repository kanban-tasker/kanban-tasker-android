@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun TaskEditorListCopyPicker(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    val picker = state.listCopy
    val dispatch: (TaskEditorListCopyAction) -> Unit = { onAction(TaskEditorAction.ListCopy(it)) }
    if (!picker.visible) {
        OutlinedButton(onClick = { dispatch(TaskEditorListCopyAction.Open(picker.window)) }, enabled = !state.lifecycleBusy) {
            Text("Copy task to list")
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = picker.query,
            onValueChange = { dispatch(TaskEditorListCopyAction.Search(picker.window, it)) },
            label = { Text("Search destination lists") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        ListCopyStatus(picker)
        ListCopyRows(state, dispatch)
        ListCopyNavigation(picker, dispatch)
    }
}

@Composable
private fun ListCopyStatus(picker: TaskEditorListCopyState) {
    picker.totalCount?.let { Text("$it matching lists", style = MaterialTheme.typography.bodySmall) }
    if (picker.loading) Text("Loading destination lists...")
    picker.error?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
    if (!picker.loading && picker.error == null && picker.items.isEmpty()) Text("No matching lists in this workspace.")
    if (picker.copying) Text("Copying task...")
    if (picker.unconfirmedCopy) Text("A copy outcome is unconfirmed. Check its destination before starting another copy.")
}

@Composable
private fun ListCopyRows(
    state: TaskEditorUiState,
    dispatch: (TaskEditorListCopyAction) -> Unit,
) {
    val picker = state.listCopy
    if (picker.items.isEmpty()) return
    LazyColumn(Modifier.fillMaxWidth().height(280.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(picker.items, key = { it.id }) { list ->
            OutlinedButton(
                onClick = { dispatch(TaskEditorListCopyAction.Copy(picker.window, list.id)) },
                enabled = state.canCopyListDestination,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Copy to ${list.name}") }
        }
    }
}

@Composable
private fun ListCopyNavigation(
    picker: TaskEditorListCopyState,
    dispatch: (TaskEditorListCopyAction) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { dispatch(TaskEditorListCopyAction.Start(picker.window)) }, enabled = !picker.loading) {
            Text("Start")
        }
        OutlinedButton(onClick = { dispatch(TaskEditorListCopyAction.Refresh(picker.window)) }, enabled = !picker.loading) {
            Text("Refresh")
        }
        OutlinedButton(onClick = { dispatch(TaskEditorListCopyAction.Close(picker.window)) }) { Text("Close") }
    }
    if (picker.hasMore) {
        OutlinedButton(
            onClick = { dispatch(TaskEditorListCopyAction.More(picker.window)) },
            enabled = !picker.loading && !picker.requiresRefresh,
        ) { Text(if (picker.windowFull) "Next window" else "More lists") }
    }
    if (picker.canAcknowledgeCopy) {
        Text("Acknowledging does not resolve or retry the previous copy. Any subsequent copy is a new request.")
        OutlinedButton(onClick = { dispatch(TaskEditorListCopyAction.AcknowledgeDestinationChecked(picker.window)) }) {
            Text("I checked the destination")
        }
    }
}
