@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun ChecklistSection(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) = EditorSection("Checklist") {
    if (state.task == null) return@EditorSection
    if (state.editingStepId != null) ChecklistStepEditor(state, onAction)
    ChecklistWindowRows(state, onAction)
    if ((state.checklistCatalog.totalCount ?: 0) > 1) {
        TextButton(
            onClick = { onAction(TaskEditorAction.ShowChecklistOrder) },
            enabled = !state.auxiliaryBusy,
        ) { Text("Reorder checklist") }
    }
    OutlinedTextField(
        value = state.newStepTitle,
        onValueChange = { onAction(TaskEditorAction.ChangeNewStepTitle(it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("New checklist step") },
    )
    TextButton(
        onClick = { onAction(TaskEditorAction.AddStep) },
        enabled =
            state.newStepTitle.isNotBlank() &&
                !state.auxiliaryBusy &&
                !state.childWriteUncertain &&
                state.checklistCatalog.loaded &&
                !state.checklistCatalog.loading,
    ) { Text("Add checklist step") }
}

@Composable
private fun ChecklistWindowRows(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    val window = state.checklistCatalog
    val list = rememberLazyListState()
    EditorCatalogViewportEffect(
        list,
        window.items.map(TaskStep::id),
        window.identity,
        window.publication,
        window.viewport,
        window.hasEarlier,
    ) {
        onAction(TaskEditorAction.ChecklistViewport(it))
    }
    ChecklistWindowStatus(window, onAction)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp), state = list) {
        if (window.hasEarlier) {
            item(key = "earlier") {
                TextButton(onClick = {
                    onAction(TaskEditorAction.ContinueChecklist(window.identity, true))
                }, enabled = !window.loading && !state.auxiliaryBusy) { Text("Earlier steps") }
            }
        }
        items(window.items, key = TaskStep::id) { ChecklistStepRow(it, state, onAction) }
        if (window.hasMore) {
            item(key = "more") {
                TextButton(onClick = {
                    onAction(TaskEditorAction.ContinueChecklist(window.identity, false))
                }, enabled = !window.loading && !state.auxiliaryBusy) { Text("More steps") }
            }
        }
    }
}

@Composable
private fun ChecklistWindowStatus(
    window: TaskEditorChecklistWindowState,
    onAction: (TaskEditorAction) -> Unit,
) {
    window.totalCount?.let { Text("${window.completedCount ?: 0} of $it steps completed") }
    if (window.loading && !window.loaded) Text("Loading checklist…")
    window.error?.let {
        Text(it.message, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { onAction(TaskEditorAction.RefreshChecklist) }, enabled = !window.loading) {
            RecoveryActionLabel("Refresh checklist")
        }
    }
    EmptyChecklistMessage(window.loaded && window.totalCount == 0)
}

@Composable
private fun EmptyChecklistMessage(visible: Boolean) {
    if (!visible) return
    Text("No checklist steps yet.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ChecklistStepRow(
    step: TaskStep,
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    if (state.editingStepId == step.id) {
        return
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = step.isComplete,
            modifier = Modifier.semantics { contentDescription = step.title },
            onCheckedChange = {
                onAction(
                    TaskEditorAction.ToggleStep(step, state.checklistCatalog.identity, state.checklistCatalog.publication),
                )
            },
            enabled = !state.auxiliaryBusy && !state.childWriteUncertain,
        )
        Text(step.title, Modifier.weight(1f))
        IconButton(
            onClick = {
                onAction(
                    TaskEditorAction.BeginStepEdit(step, state.checklistCatalog.identity, state.checklistCatalog.publication),
                )
            },
            enabled = !state.auxiliaryBusy,
        ) { Icon(Icons.Outlined.Edit, "Edit checklist step") }
        IconButton(
            onClick = {
                onAction(
                    TaskEditorAction.DeleteStep(step.id, state.checklistCatalog.identity, state.checklistCatalog.publication),
                )
            },
            enabled = !state.auxiliaryBusy,
        ) { Icon(Icons.Outlined.Delete, "Delete checklist step") }
    }
}

@Composable
private fun ChecklistStepEditor(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = state.editingStepTitle,
            onValueChange = { onAction(TaskEditorAction.ChangeStepEditTitle(it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Checklist title") },
            enabled = !state.auxiliaryBusy,
            singleLine = true,
        )
        if ((state.failure as? AppError.Conflict)?.code == "step_title_changed") {
            Text(
                "This step was renamed elsewhere. Review the latest title before saving. Your draft is kept.",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (state.editingStepOriginalTitle == null) {
            Text("Review the latest title before saving this restored edit. Your draft will be kept.")
        } else {
            Text("Title being replaced: ${state.editingStepOriginalTitle}")
        }
        TextButton(
            onClick = { onAction(TaskEditorAction.ReviewStepEdit) },
            enabled = !state.auxiliaryBusy && !state.childWriteUncertain,
        ) { Text("Review latest title") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = { onAction(TaskEditorAction.CancelStepEdit) },
                enabled = !state.auxiliaryBusy,
            ) { Text("Cancel") }
            TextButton(
                onClick = { onAction(TaskEditorAction.SaveStepEdit) },
                enabled =
                    state.editingStepTitle.isNotBlank() &&
                        state.editingStepOriginalTitle != null &&
                        !state.auxiliaryBusy &&
                        !state.childWriteUncertain,
            ) { Text("Save") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChecklistOrderSheet(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    val order = state.checklistOrder
    if (!order.visible) return
    ModalBottomSheet(
        onDismissRequest = { if (!order.saving) onAction(TaskEditorAction.CancelChecklistOrder) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Reorder checklist", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Each move is saved immediately. Done closes this view.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            order.failureMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                if (state.checklistCatalog.hasEarlier) {
                    item(key = "earlier") {
                        TextButton(
                            onClick = { onAction(TaskEditorAction.ContinueChecklist(state.checklistCatalog.identity, true)) },
                            enabled =
                                !order.saving && !state.checklistCatalog.loading,
                        ) { Text("Earlier steps") }
                    }
                }
                items(state.checklistCatalog.items, key = TaskStep::id) { step ->
                    ChecklistOrderRow(step, state, onAction)
                }
                if (state.checklistCatalog.hasMore) {
                    item(key = "more") {
                        TextButton(
                            onClick = { onAction(TaskEditorAction.ContinueChecklist(state.checklistCatalog.identity, false)) },
                            enabled =
                                !order.saving && !state.checklistCatalog.loading,
                        ) { Text("More steps") }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = { onAction(TaskEditorAction.CancelChecklistOrder) },
                    enabled = !order.saving,
                ) { Text("Done") }
            }
        }
    }
}

@Composable
private fun ChecklistOrderRow(
    step: TaskStep,
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    val window = state.checklistCatalog
    val index = window.items.indexOfFirst { it.id == step.id }
    val enabled = !state.checklistOrder.saving && !window.loading && !state.childWriteUncertain
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(step.title, Modifier.weight(1f))
        IconButton(
            onClick = {
                onAction(
                    TaskEditorAction.MoveChecklistStep(step.id, -1, state.checklistCatalog.identity, state.checklistCatalog.publication),
                )
            },
            enabled =
                enabled && (index > 0 || window.hasEarlier),
        ) {
            Icon(Icons.Outlined.ArrowUpward, "Move ${step.title} up")
        }
        IconButton(
            onClick = {
                onAction(
                    TaskEditorAction.MoveChecklistStep(step.id, 1, state.checklistCatalog.identity, state.checklistCatalog.publication),
                )
            },
            enabled =
                enabled && (index < window.items.lastIndex || window.hasMore),
        ) {
            Icon(Icons.Outlined.ArrowDownward, "Move ${step.title} down")
        }
    }
}
