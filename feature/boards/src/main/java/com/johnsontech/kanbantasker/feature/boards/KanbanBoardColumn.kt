@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Reorder
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardOptions

@Composable
@Suppress("LongParameterList")
internal fun BoardColumn(
    column: KanbanColumn,
    tasks: List<KanbanTask>,
    authoritativeTaskCount: Int,
    tagCatalog: List<TaskTag>,
    listState: LazyListState,
    collapsed: Boolean,
    pending: Set<Int>,
    insertionIndex: Int?,
    reorderEnabled: Boolean,
    onToggle: () -> Unit,
    onOpenTask: (Int) -> Unit,
    onMoveSheet: (KanbanTask) -> Unit,
    onCreateTask: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReorderTasks: () -> Unit,
    onDragStart: (KanbanTask, Int, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
) {
    Card(Modifier.width(320.dp).fillMaxSize()) {
        Column(Modifier.padding(12.dp)) {
            BoardColumnHeader(
                column,
                authoritativeTaskCount.toLong(),
                collapsed,
                onCreateTask,
                onToggle,
                onEdit,
                onDelete,
                reorderEnabled,
                onReorderTasks,
            )
            if (!collapsed) {
                BoardColumnTasks(
                    tasks,
                    tagCatalog,
                    listState,
                    pending,
                    insertionIndex,
                    reorderEnabled,
                    onOpenTask,
                    onMoveSheet,
                    onDragStart,
                    onDrag,
                    onDragEnd,
                )
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
internal fun BoardColumnHeader(
    column: KanbanColumn,
    taskCount: Long,
    collapsed: Boolean,
    onCreateTask: () -> Unit,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    reorderEnabled: Boolean,
    onReorderTasks: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column {
            Text(column.columnName, style = MaterialTheme.typography.titleMedium)
            Text(columnTaskCountLabel(column, taskCount), style = MaterialTheme.typography.labelMedium)
        }
        Row {
            IconButton(onClick = onCreateTask) { Icon(Icons.Outlined.Add, "Add task") }
            IconButton(onClick = onToggle) {
                Icon(if (collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess, "Toggle column")
            }
            ColumnActionsMenu(onEdit, onDelete, reorderEnabled, onReorderTasks)
        }
    }
}

private fun columnTaskCountLabel(
    column: KanbanColumn,
    taskCount: Long,
): String = if (column.maxTaskLimit > 0) "$taskCount/${column.maxTaskLimit} WIP" else "$taskCount tasks"

@Composable
@Suppress("LongParameterList")
private fun ColumnActionsMenu(
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    reorderEnabled: Boolean,
    onReorderTasks: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Column actions") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            ColumnMenuItem("Reorder tasks", Icons.Outlined.Reorder, reorderEnabled, onReorderTasks) { menu = false }
            ColumnMenuItem("Edit", Icons.Outlined.Edit, true, onEdit) { menu = false }
            ColumnMenuItem("Delete", Icons.Outlined.Delete, true, onDelete) { menu = false }
        }
    }
}

@Composable
private fun ColumnMenuItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    closeMenu: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = {
            closeMenu()
            onClick()
        },
        enabled = enabled,
        leadingIcon = { Icon(icon, null) },
    )
}

@Composable
@Suppress("LongParameterList")
private fun BoardColumnTasks(
    tasks: List<KanbanTask>,
    tagCatalog: List<TaskTag>,
    listState: LazyListState,
    pending: Set<Int>,
    insertionIndex: Int?,
    reorderEnabled: Boolean,
    onOpenTask: (Int) -> Unit,
    onMoveSheet: (KanbanTask) -> Unit,
    onDragStart: (KanbanTask, Int, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
) {
    EmptyColumnDropTarget(tasks.isEmpty())
    val itemCount = tasks.size + if (insertionIndex == tasks.size) 1 else 0
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(itemCount, key = { position -> tasks.getOrNull(position)?.let { "task-${it.id}" } ?: "end-drop-target" }) { position ->
            if (insertionIndex == position) {
                HorizontalDivider(thickness = 3.dp, color = MaterialTheme.colorScheme.primary)
            }
            tasks.getOrNull(position)?.let { task ->
                DraggableTaskCard(
                    task,
                    tagCatalog,
                    task.id in pending,
                    reorderEnabled,
                    onOpenTask,
                    onMoveSheet,
                    { pointerPosition -> onDragStart(task, position, pointerPosition) },
                    onDrag,
                    onDragEnd,
                )
            }
        }
    }
}

@Composable
private fun EmptyColumnDropTarget(visible: Boolean) {
    if (!visible) return
    Text(
        "Drop tasks here",
        Modifier.fillMaxWidth().padding(vertical = 30.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
@Suppress("LongParameterList")
private fun DraggableTaskCard(
    task: KanbanTask,
    tagCatalog: List<TaskTag>,
    pending: Boolean,
    reorderEnabled: Boolean,
    onOpenTask: (Int) -> Unit,
    onMoveSheet: (KanbanTask) -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
) {
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val dragModifier =
        if (reorderEnabled) {
            Modifier.pointerInput(task.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = currentOnDragStart,
                    onDragEnd = currentOnDragEnd,
                    onDragCancel = currentOnDragEnd,
                    onDrag = { change, amount ->
                        change.consume()
                        currentOnDrag(amount)
                    },
                )
            }
        } else {
            Modifier
        }
    Box(
        Modifier
            .then(dragModifier)
            .graphicsLayer { alpha = if (pending) .62f else 1f },
    ) {
        TaskSummaryCard(
            task = task,
            actions =
                TaskSummaryCardActions(
                    open = { onOpenTask(task.id) },
                    openOverflow = { onMoveSheet(task) },
                    additionalAccessibilityActions = taskMoveAccessibilityActions(task, onMoveSheet),
                ),
            options = TaskSummaryCardOptions(tagCatalog = tagCatalog),
        )
    }
}

internal fun taskMoveAccessibilityActions(
    task: KanbanTask,
    onMoveSheet: (KanbanTask) -> Unit,
): List<CustomAccessibilityAction> =
    listOf(
        CustomAccessibilityAction("Move to column") {
            onMoveSheet(task)
            true
        },
        CustomAccessibilityAction("Move before another task") {
            onMoveSheet(task)
            true
        },
        CustomAccessibilityAction("Move after another task") {
            onMoveSheet(task)
            true
        },
    )
