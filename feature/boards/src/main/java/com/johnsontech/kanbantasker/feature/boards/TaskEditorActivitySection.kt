@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun ActivitySection(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) = EditorSection("Activity") {
    if (state.task == null) return@EditorSection
    if (state.editingActivityId != null) ActivityEditForm(state, onAction)
    ActivityWindowRows(state, onAction)
    NewCommentEditor(state, onAction)
}

@Composable
private fun ActivityWindowRows(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    val window = state.activityCatalog
    val list = rememberLazyListState()
    EditorCatalogViewportEffect(
        list,
        window.items.map(TaskActivityEntry::id),
        window.identity,
        window.publication,
        window.viewport,
        window.hasEarlier,
    ) {
        onAction(TaskEditorAction.ActivityViewport(it))
    }
    window.totalCount?.let { Text("$it activity entries") }
    if (window.loading) Text("Loading activity…")
    window.error?.let {
        Text(it.message, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { onAction(TaskEditorAction.RefreshActivity) }, enabled = !window.loading) {
            RecoveryActionLabel("Refresh activity")
        }
    }
    EmptyActivityMessage(window.loaded && window.totalCount == 0)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp), state = list) {
        if (window.hasEarlier) {
            item(key = "newer") {
                TextButton(onClick = {
                    onAction(TaskEditorAction.ContinueActivity(window.identity, true))
                }, enabled = !window.loading) { Text("Newer activity") }
            }
        }
        items(window.items, key = TaskActivityEntry::id) { ActivityEntry(state, it, onAction) }
        if (window.hasMore) {
            item(key = "older") {
                TextButton(onClick = {
                    onAction(TaskEditorAction.ContinueActivity(window.identity, false))
                }, enabled = !window.loading) { Text("Older activity") }
            }
        }
    }
}

@Composable
private fun EmptyActivityMessage(visible: Boolean) {
    if (!visible) return
    Text("No activity yet.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ActivityEntry(
    state: TaskEditorUiState,
    entry: TaskActivityEntry,
    onAction: (TaskEditorAction) -> Unit,
) {
    if (state.editingActivityId == entry.id) {
        return
    } else {
        ActivityEntryRow(entry, state, onAction)
    }
}

@Composable
private fun ActivityEditForm(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    OutlinedTextField(
        value = state.editingActivityBody,
        onValueChange = { onAction(TaskEditorAction.ChangeActivityEditBody(it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Edit comment") },
        minLines = 2,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            onClick = { onAction(TaskEditorAction.SaveActivityEdit) },
            enabled = state.editingActivityBody.isNotBlank() && !state.auxiliaryBusy && !state.childWriteUncertain,
        ) { Text("Save") }
        TextButton(onClick = { onAction(TaskEditorAction.CancelActivityEdit) }) { Text("Cancel") }
    }
}

@Composable
private fun ActivityEntryRow(
    entry: TaskActivityEntry,
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${entry.authorDisplayName}: ${entry.body}", Modifier.weight(1f))
        ActivityEntryActions(entry, state, onAction)
    }
}

@Composable
private fun ActivityEntryActions(
    entry: TaskActivityEntry,
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    if (entry.authorUserProfileId != state.currentUserId) return
    IconButton(
        onClick = {
            onAction(
                TaskEditorAction.BeginActivityEdit(entry, state.activityCatalog.identity, state.activityCatalog.publication),
            )
        },
        enabled = !state.auxiliaryBusy && !state.childWriteUncertain,
    ) { Icon(Icons.Outlined.Edit, "Edit comment") }
    IconButton(
        onClick = {
            onAction(
                TaskEditorAction.DeleteActivity(entry.id, state.activityCatalog.identity, state.activityCatalog.publication),
            )
        },
        enabled = !state.auxiliaryBusy && !state.childWriteUncertain,
    ) { Icon(Icons.Outlined.Delete, "Delete comment") }
}

@Composable
private fun NewCommentEditor(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    OutlinedTextField(
        value = state.newComment,
        onValueChange = { onAction(TaskEditorAction.ChangeNewComment(it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Comment") },
        minLines = 2,
    )
    TextButton(
        onClick = { onAction(TaskEditorAction.AddComment) },
        enabled = state.newComment.isNotBlank() && !state.auxiliaryBusy && !state.childWriteUncertain && state.activityCatalog.loaded,
    ) { Text("Add comment") }
}
