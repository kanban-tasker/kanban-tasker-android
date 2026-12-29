@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet

@Composable
internal fun MoveTaskSheet(
    task: KanbanTask,
    columns: List<KanbanColumn>,
    allTasks: List<KanbanTask>,
    onDismiss: () -> Unit,
    onMove: (String, List<KanbanTask>, Int) -> Unit,
) {
    var target by remember(task.id) { mutableStateOf(task.category) }
    val targetTasks = allTasks.filter { it.category == target && it.id != task.id }
    KanbanModalSheet(
        title = "Move ${task.title}",
        supportingText = "Choose a column and an accessible position.",
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 640.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            ColumnSelector(columns, target, onTargetChange = { target = it })
            TaskPositionSelector(target, targetTasks, onMove)
        }
    }
}

@Composable
private fun ColumnSelector(
    columns: List<KanbanColumn>,
    target: String,
    onTargetChange: (String) -> Unit,
) {
    Text("Choose a column", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        columns.forEach { column ->
            FilterChip(
                selected = target == column.columnName,
                onClick = { onTargetChange(column.columnName) },
                label = { Text(column.columnName) },
            )
        }
    }
}

@Composable
private fun TaskPositionSelector(
    target: String,
    targetTasks: List<KanbanTask>,
    onMove: (String, List<KanbanTask>, Int) -> Unit,
) {
    Text("Position", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelLarge)
    targetTasks.forEachIndexed { index, other ->
        TextButton(onClick = { onMove(target, targetTasks, index) }) {
            Text("Move before ${other.title}")
        }
        TextButton(onClick = { onMove(target, targetTasks, index + 1) }) {
            Text("Move after ${other.title}")
        }
    }
    if (targetTasks.isEmpty()) {
        TextButton(onClick = { onMove(target, targetTasks, 0) }) { Text("Move to empty column") }
    }
}
