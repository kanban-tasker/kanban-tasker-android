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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner

@Composable
@Suppress("LongParameterList")
internal fun ColumnManagerSheet(
    visible: Boolean,
    state: ColumnManagerUiState,
    catalog: ColumnManagerWindowState,
    reads: ColumnManagerReadActions,
    columns: List<KanbanColumn>,
    onDismiss: () -> Unit,
    onDismissDiscard: () -> Unit,
    onDiscard: () -> Unit,
    onCreate: () -> Unit,
    onEdit: (KanbanColumn) -> Unit,
    onMove: (Int, Int) -> Unit,
    onSaveOrder: () -> Unit,
    onViewPlans: () -> Unit,
    onDelete: (Int) -> Unit,
) {
    if (!visible) return
    var deleting by remember { mutableStateOf<KanbanColumn?>(null) }
    KanbanModalSheet(
        title = "Columns",
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 640.dp),
        expandOnOpen = true,
        actions = {
            Button(onClick = onCreate, enabled = catalog.ready && !state.saving) {
                Icon(Icons.Outlined.Add, contentDescription = null)
                Text("Add column")
            }
        },
    ) {
        ColumnManagerContent(
            state = state,
            catalog = catalog,
            reads = reads,
            columns = columns,
            onDismiss = onDismiss,
            onEdit = onEdit,
            onMove = onMove,
            onSaveOrder = onSaveOrder,
            onViewPlans = onViewPlans,
            onRequestDelete = { deleting = it },
        )
    }
    if (state.discardConfirmationVisible) {
        DiscardOrderDialog("Discard column order changes?", onDismissDiscard, onDiscard)
    }
    deleting?.let { column ->
        DeleteColumnDialog(
            column = column,
            onDismiss = { deleting = null },
            onConfirm = {
                deleting = null
                onDelete(column.id)
            },
        )
    }
}

@Composable
@Suppress("LongParameterList")
private fun ColumnManagerContent(
    state: ColumnManagerUiState,
    catalog: ColumnManagerWindowState,
    reads: ColumnManagerReadActions,
    columns: List<KanbanColumn>,
    onDismiss: () -> Unit,
    onEdit: (KanbanColumn) -> Unit,
    onMove: (Int, Int) -> Unit,
    onSaveOrder: () -> Unit,
    onViewPlans: () -> Unit,
    onRequestDelete: (KanbanColumn) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 560.dp)
            .padding(horizontal = 16.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ColumnManagerFeedback(state, catalog, reads, onViewPlans)
        val orderedColumns = state.orderedColumns(columns)
        if (orderedColumns.isEmpty()) {
            Text(if (catalog.headers.loaded) "Add the first column to start organizing tasks." else "Loading columns…")
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("column-manager-window")) {
            itemsIndexed(orderedColumns, key = {
                _,
                column,
                ->
                column.id
            }, contentType = { _, _ -> "column-manager-row" }) { index, column ->
                ColumnManagerRow(
                    column = column,
                    enabled = catalog.ready && !state.saving,
                    canMoveUp = catalog.ready && !state.saving && index > 0,
                    canMoveDown = catalog.ready && !state.saving && index < orderedColumns.lastIndex,
                    onEdit = { onEdit(column) },
                    onMoveUp = { onMove(column.id, -1) },
                    onMoveDown = { onMove(column.id, 1) },
                    onDelete = { onRequestDelete(column) },
                )
                HorizontalDivider()
            }
        }
        ColumnManagerNavigation(state, catalog, reads)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(onClick = onDismiss, enabled = !state.saving) { Text("Cancel") }
            Button(onClick = onSaveOrder, enabled = state.canSave) {
                Text(if (state.saving) "Saving..." else "Save order")
            }
        }
    }
}

@Composable
private fun ColumnManagerFeedback(
    state: ColumnManagerUiState,
    catalog: ColumnManagerWindowState,
    reads: ColumnManagerReadActions,
    onViewPlans: () -> Unit,
) {
    (catalog.headers.error ?: state.error)?.let { error ->
        OperationErrorBanner(error, OperationErrorActions(retry = { reads.refresh(catalog.generation) }, viewPlans = onViewPlans))
    }
    if (state.dirty && (catalog.headers.hasEarlier || catalog.headers.hasMore)) {
        Text("Save or cancel this order before browsing more columns.")
    }
}

@Composable
private fun ColumnManagerNavigation(
    state: ColumnManagerUiState,
    catalog: ColumnManagerWindowState,
    reads: ColumnManagerReadActions,
) {
    val enabled = catalog.ready && !state.dirty && !state.saving
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        if (catalog.headers.hasEarlier) {
            TextButton(onClick = { reads.read(true, catalog.generation) }, enabled = enabled) { Text("Previous columns") }
        }
        if (catalog.headers.hasMore) {
            TextButton(onClick = { reads.read(false, catalog.generation) }, enabled = enabled) { Text("More columns") }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun ColumnManagerRow(
    column: KanbanColumn,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(
                    column.columnName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Text(if (column.maxTaskLimit > 0) "WIP limit ${column.maxTaskLimit}" else "No WIP limit")
            },
            leadingContent = {
                ReorderHandle(column.columnName, canMoveUp, canMoveDown, onMoveUp, onMoveDown)
            },
        )
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onMoveUp, enabled = canMoveUp) { Icon(Icons.Outlined.KeyboardArrowUp, "Move ${column.columnName} up") }
            IconButton(
                onClick = onMoveDown,
                enabled = canMoveDown,
            ) { Icon(Icons.Outlined.KeyboardArrowDown, "Move ${column.columnName} down") }
            IconButton(onClick = onEdit, enabled = enabled) { Icon(Icons.Outlined.Edit, "Edit ${column.columnName}") }
            IconButton(onClick = onDelete, enabled = enabled) { Icon(Icons.Outlined.Delete, "Delete ${column.columnName}") }
        }
    }
}

@Composable
private fun DeleteColumnDialog(
    column: KanbanColumn,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    var confirmation by remember(column.id) { mutableStateOf("") }
    val canDelete = confirmation == column.columnName
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete ${column.columnName}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "This permanently deletes the column and all its tasks, including archived or filtered tasks. This cannot be undone.",
                )
                run {
                    androidx.compose.material3.OutlinedTextField(
                        value = confirmation,
                        onValueChange = { confirmation = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Type ${column.columnName} to confirm") },
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = canDelete) {
                Text("Delete column and tasks")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
