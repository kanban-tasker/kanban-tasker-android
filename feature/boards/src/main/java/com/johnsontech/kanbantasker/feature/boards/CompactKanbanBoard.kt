@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardOptions

private const val COMPACT_CARD_LIMIT = 8

@Composable
@Suppress("LongParameterList")
internal fun CompactBoard(
    columns: List<KanbanColumn>,
    tasks: List<KanbanTask>,
    authoritativeTaskCounts: Map<String, Int>,
    tagCatalog: List<TaskTag>,
    collapsed: Set<Int>,
    pending: Set<Int>,
    reorderEnabled: Boolean,
    reorderDisabledReason: String?,
    onToggle: (Int) -> Unit,
    onOpenTask: (Int) -> Unit,
    onMoveSheet: (KanbanTask) -> Unit,
    onCreateTask: (String) -> Unit,
    onEditColumn: (KanbanColumn) -> Unit,
    onDeleteColumn: (KanbanColumn) -> Unit,
    onReorderTasks: (Int) -> Unit,
) {
    val expanded = remember { mutableStateMapOf<Int, Boolean>() }
    LazyColumn(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        itemsIndexed(columns, key = { _, column -> column.id }) { index, column ->
            CompactBoardColumn(
                column = column,
                tasks = tasks.filter { it.category == column.columnName },
                authoritativeTaskCount = authoritativeTaskCounts[column.columnName] ?: 0,
                tagCatalog = tagCatalog,
                collapsed = column.id in collapsed,
                expanded = expanded[column.id] == true,
                pending = pending,
                reorderEnabled = reorderEnabled,
                reorderDisabledReason = reorderDisabledReason,
                onToggle = { onToggle(column.id) },
                onExpand = { expanded[column.id] = expanded[column.id] != true },
                onOpenTask = onOpenTask,
                onMoveSheet = onMoveSheet,
                onCreateTask = { onCreateTask(column.columnName) },
                onEditColumn = { onEditColumn(column) },
                onDeleteColumn = { onDeleteColumn(column) },
                onReorderTasks = { onReorderTasks(column.id) },
                showSeparator = index < columns.lastIndex,
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun CompactBoardColumn(
    column: KanbanColumn,
    tasks: List<KanbanTask>,
    authoritativeTaskCount: Int,
    tagCatalog: List<TaskTag>,
    collapsed: Boolean,
    expanded: Boolean,
    pending: Set<Int>,
    reorderEnabled: Boolean,
    reorderDisabledReason: String?,
    onToggle: () -> Unit,
    onExpand: () -> Unit,
    onOpenTask: (Int) -> Unit,
    onMoveSheet: (KanbanTask) -> Unit,
    onCreateTask: () -> Unit,
    onEditColumn: () -> Unit,
    onDeleteColumn: () -> Unit,
    onReorderTasks: () -> Unit,
    showSeparator: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CompactColumnHeader(
            column = column,
            taskCount = authoritativeTaskCount.toLong(),
            collapsed = collapsed,
            reorderEnabled = reorderEnabled,
            reorderDisabledReason = reorderDisabledReason,
            onToggle = onToggle,
            onCreateTask = onCreateTask,
            onEditColumn = onEditColumn,
            onDeleteColumn = onDeleteColumn,
            onReorderTasks = onReorderTasks,
        )
        if (!collapsed) {
            CompactColumnTasks(tasks, tagCatalog, expanded, pending, onExpand, onOpenTask, onMoveSheet)
        }
        if (showSeparator) {
            HorizontalDivider(
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
internal fun CompactColumnHeader(
    column: KanbanColumn,
    taskCount: Long,
    collapsed: Boolean,
    reorderEnabled: Boolean,
    reorderDisabledReason: String?,
    onToggle: () -> Unit,
    onCreateTask: () -> Unit,
    onEditColumn: () -> Unit,
    onDeleteColumn: () -> Unit,
    onReorderTasks: () -> Unit,
) {
    val taskReorderEnabled = reorderEnabled && taskCount >= 2
    val taskReorderDisabledReason =
        when {
            taskCount < 2 -> "At least two active tasks are required to reorder"
            else -> reorderDisabledReason ?: "Task reordering unavailable"
        }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column {
            Text(column.columnName, style = MaterialTheme.typography.titleMedium)
            Text(columnTaskCount(column, taskCount), style = MaterialTheme.typography.labelMedium)
        }
        Row {
            FilledTonalIconButton(
                onClick = onReorderTasks,
                enabled = taskReorderEnabled,
                modifier =
                    Modifier.semantics {
                        if (!taskReorderEnabled) {
                            stateDescription = taskReorderDisabledReason
                        }
                    },
            ) { Icon(Icons.Outlined.SwapVert, "Reorder tasks in ${column.columnName}") }
            CompactColumnMenu(column, collapsed, onToggle, onCreateTask, onEditColumn, onDeleteColumn)
        }
    }
}

private fun columnTaskCount(
    column: KanbanColumn,
    count: Long,
): String = if (column.maxTaskLimit > 0) "$count/${column.maxTaskLimit} WIP" else "$count tasks"

@Composable
@Suppress("LongParameterList")
private fun CompactColumnMenu(
    column: KanbanColumn,
    collapsed: Boolean,
    onToggle: () -> Unit,
    onCreateTask: () -> Unit,
    onEditColumn: () -> Unit,
    onDeleteColumn: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Outlined.MoreVert, "${column.columnName} actions") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            CompactColumnMenuItem("Add task here", Icons.Outlined.Add, onCreateTask) { expanded = false }
            CompactColumnMenuItem(
                if (collapsed) "Expand column" else "Collapse column",
                if (collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                onToggle,
            ) { expanded = false }
            CompactColumnMenuItem("Edit column", Icons.Outlined.Edit, onEditColumn) { expanded = false }
            CompactColumnMenuItem("Delete column", Icons.Outlined.Delete, onDeleteColumn) { expanded = false }
        }
    }
}

@Composable
private fun CompactColumnMenuItem(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(text) },
        onClick = {
            onDismiss()
            onClick()
        },
        leadingIcon = { Icon(icon, contentDescription = null) },
    )
}

@Composable
@Suppress("LongParameterList")
private fun CompactColumnTasks(
    tasks: List<KanbanTask>,
    tagCatalog: List<TaskTag>,
    expanded: Boolean,
    pending: Set<Int>,
    onExpand: () -> Unit,
    onOpenTask: (Int) -> Unit,
    onMoveSheet: (KanbanTask) -> Unit,
) {
    visibleCompactTasks(tasks, expanded).forEach { task ->
        CompactTaskRow(task, tagCatalog, task.id in pending, onOpenTask, onMoveSheet)
    }
    CompactExpansionButton(tasks.size, expanded, onExpand)
}

private fun visibleCompactTasks(
    tasks: List<KanbanTask>,
    expanded: Boolean,
): List<KanbanTask> = if (expanded) tasks else tasks.take(COMPACT_CARD_LIMIT)

@Composable
private fun CompactTaskRow(
    task: KanbanTask,
    tagCatalog: List<TaskTag>,
    pending: Boolean,
    onOpenTask: (Int) -> Unit,
    onMoveSheet: (KanbanTask) -> Unit,
) {
    Box(
        Modifier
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

@Composable
private fun CompactExpansionButton(
    taskCount: Int,
    expanded: Boolean,
    onExpand: () -> Unit,
) {
    if (taskCount <= COMPACT_CARD_LIMIT) return
    TextButton(onClick = onExpand) { Text(if (expanded) "Show less" else "Show all $taskCount") }
}
