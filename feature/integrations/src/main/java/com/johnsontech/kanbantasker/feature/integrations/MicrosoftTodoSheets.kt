@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.feature.integrations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoTask
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet

@Composable
internal fun MicrosoftTodoSheets(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
    onViewPlans: () -> Unit,
) {
    if (state.listPickerVisible) MicrosoftTodoListPickerSheet(state, actions)
    if (state.filterSheetVisible) MicrosoftTodoFilterSheet(state, actions)
    if (state.connectionSheetVisible) MicrosoftTodoConnectionSheet(state, actions)
    state.importRequest?.let { request ->
        KanbanModalSheet(
            title = if (request.count == 1) "Import task" else "Import ${request.count} tasks",
            supportingText = "Imported items are independent Kanban Tasker copies.",
            onDismissRequest = actions.dismissImportSheet,
        ) {
            MicrosoftTodoImportSheetContent(state, actions, onViewPlans)
        }
    }
    state.detailTask?.let { task -> MicrosoftTodoDetailSheet(task, actions) }
}

@Composable
private fun MicrosoftTodoListPickerSheet(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
) {
    val query = state.listPickerSearch.trim()
    val lists =
        state.snapshot?.lists.orEmpty().filter {
            query.isBlank() || it.displayName.contains(query, ignoreCase = true)
        }
    KanbanModalSheet(title = "Microsoft To Do list", onDismissRequest = actions.dismissListPicker) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            OutlinedTextField(
                value = state.listPickerSearch,
                onValueChange = actions.updateListPickerSearch,
                label = { Text("Search lists") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                item {
                    ListPickerRow(
                        label = "All lists",
                        selected = state.filters.listId == null,
                        onClick = { actions.selectList(null) },
                    )
                }
                items(lists, key = { it.externalListId }) { list ->
                    ListPickerRow(
                        label = list.displayName,
                        selected = state.filters.listId == list.externalListId,
                        onClick = { actions.selectList(list.externalListId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ListPickerRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun MicrosoftTodoFilterSheet(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
) {
    KanbanModalSheet(
        title = "Filters",
        supportingText = "Narrow the Microsoft tasks shown on this screen.",
        onDismissRequest = actions.dismissFilterSheet,
        actions = {
            TextButton(onClick = actions.resetFilters) { Text("Reset") }
            TextButton(onClick = actions.dismissFilterSheet) { Text("Done") }
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            FilterSwitchRow("Today", state.filters.today, actions.toggleToday)
            FilterSwitchRow("Important", state.filters.important, actions.toggleImportant)
            FilterSwitchRow("Planned", state.filters.planned, actions.togglePlanned)
            FilterSwitchRow("Show completed", state.filters.showCompleted, actions.toggleShowCompleted)
        }
    }
}

@Composable
private fun FilterSwitchRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(checked, role = Role.Switch) { onToggle() },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun MicrosoftTodoConnectionSheet(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
) {
    KanbanModalSheet(
        title = "Manage connection",
        supportingText = state.status?.accountName?.takeIf(String::isNotBlank),
        onDismissRequest = actions.dismissConnectionSheet,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "Disconnecting stops Microsoft To Do access. Tasks already imported into Kanban Tasker remain independent copies.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = actions.disconnect,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Disconnect Microsoft To Do") }
        }
    }
}

@Composable
private fun MicrosoftTodoDetailSheet(
    task: MicrosoftTodoTask,
    actions: MicrosoftTodoActions,
) {
    KanbanModalSheet(title = task.title, onDismissRequest = actions.dismissDetails) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DetailRow("List", task.externalListName)
            DetailRow("Status", task.status.readableValue())
            DetailRow("Importance", task.importance.readableValue())
            task.body?.takeIf(String::isNotBlank)?.let {
                HorizontalDivider()
                Text("Notes", style = MaterialTheme.typography.titleSmall)
                Text(it)
            }
            task.startAt?.let { DetailRow("Starts", it.localizedLabel()) }
            task.dueAt?.let { DetailRow("Due", it.localizedLabel()) }
            task.reminderAt?.let { DetailRow("Reminder", it.localizedLabel()) }
            task.categories?.takeIf(String::isNotBlank)?.let { DetailRow("Categories", it) }
            DetailRow("Checklist", "${task.completedChecklistCount} of ${task.checklistCount} completed")
            Button(
                onClick = { actions.requestSingleImport(task.externalListId, task.externalTaskId) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Import to Kanban") }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Text(value, Modifier.weight(2f), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
