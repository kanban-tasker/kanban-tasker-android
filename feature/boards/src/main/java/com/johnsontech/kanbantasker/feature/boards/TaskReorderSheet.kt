@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner

@Composable
@Suppress("LongParameterList")
internal fun TaskReorderSheet(
    state: TaskReorderUiState,
    onDismiss: () -> Unit,
    onDismissDiscard: () -> Unit,
    onDiscard: () -> Unit,
    onMove: (Int, Int) -> Unit,
    onSave: () -> Unit,
    reads: TaskOrderReadActions,
    onViewPlans: () -> Unit,
) {
    if (!state.visible) return
    val tasks = state.orderedTasks()
    val list = rememberLazyListState()
    BoardTaskWindowViewportEffect(state.window, list, BoardTaskWindowCallbacks(reads.viewport, reads.previous, reads.more, reads.refresh))
    KanbanModalSheet(
        title = "Reorder ${state.columnName.ifBlank { "tasks" }}",
        supportingText = "Changes are saved only when you choose Save order.",
        expandOnOpen = true,
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 640.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TaskOrderFeedback(state, reads, onViewPlans)
            if (tasks.size < 2) {
                Text(if (state.window.loaded) "This column needs at least two active tasks to reorder." else "Loading task order…")
            } else {
                TaskOrderRows(state, list, onMove, Modifier.fillMaxWidth().weight(1f, fill = false))
            }
            TaskOrderButtons(state, onDismiss, onSave)
        }
    }
    if (state.discardConfirmationVisible) {
        DiscardOrderDialog("Discard task order changes?", onDismissDiscard, onDiscard)
    }
}

@Composable
private fun TaskOrderFeedback(
    state: TaskReorderUiState,
    reads: TaskOrderReadActions,
    onViewPlans: () -> Unit,
) {
    state.error?.let { error ->
        OperationErrorBanner(error = error, actions = OperationErrorActions(retry = reads.refresh, viewPlans = onViewPlans))
    }
    if (state.dirty && (state.window.hasMore || state.window.hasEarlier)) {
        Text("Save or cancel this order before browsing more tasks.")
    }
}

@Composable
private fun TaskOrderRows(
    state: TaskReorderUiState,
    list: LazyListState,
    onMove: (Int, Int) -> Unit,
    modifier: Modifier,
) {
    val tasks = state.orderedTasks()
    val enabled = state.ready && !state.saving
    LazyColumn(state = list, modifier = modifier.testTag(TASK_ORDER_ROWS_TAG)) {
        itemsIndexed(tasks, key = { _, task -> task.id }, contentType = { _, _ -> "task-order-row" }) { index, task ->
            TaskReorderRow(
                task = task,
                canMoveUp = enabled && index > 0,
                canMoveDown = enabled && index < tasks.lastIndex,
                onMoveUp = { onMove(task.id, -1) },
                onMoveDown = { onMove(task.id, 1) },
            )
            if (index < tasks.lastIndex) HorizontalDivider()
        }
    }
}

internal const val TASK_ORDER_ROWS_TAG = "task-order-rows"

@Composable
private fun TaskOrderButtons(
    state: TaskReorderUiState,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        TextButton(onClick = onDismiss, enabled = !state.saving) { Text("Cancel") }
        Button(onClick = onSave, enabled = state.canSave) { Text(if (state.saving) "Saving..." else "Save order") }
    }
}

@Composable
private fun TaskReorderRow(
    task: BoardTaskSummary,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(task.title, maxLines = 2) },
        leadingContent = {
            ReorderHandle(task.title, canMoveUp, canMoveDown, onMoveUp, onMoveDown)
        },
        trailingContent = {
            Row {
                IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                    Icon(Icons.Outlined.KeyboardArrowUp, "Move ${task.title} up")
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                    Icon(Icons.Outlined.KeyboardArrowDown, "Move ${task.title} down")
                }
            }
        },
    )
}

@Composable
internal fun DiscardOrderDialog(
    title: String,
    onDismiss: () -> Unit,
    onDiscard: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text("Your unsaved ordering changes will be lost.") },
        confirmButton = { TextButton(onClick = onDiscard) { Text("Discard") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep editing") } },
    )
}
