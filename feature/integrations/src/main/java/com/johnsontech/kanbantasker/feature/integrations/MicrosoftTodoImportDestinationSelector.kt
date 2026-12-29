@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.feature.integrations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.ui.ColumnChoiceActions
import com.johnsontech.kanbantasker.core.ui.ColumnChoiceContent
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage

@Composable
internal fun MicrosoftTodoImportSheetContent(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
    onViewPlans: () -> Unit,
) {
    val destination = state.importDestination
    if (destination.catalogPicker != null) {
        MicrosoftTodoCatalogPane(destination, actions.importDestination)
        return
    }
    if (destination.columnPickerVisible && destination.columnChoices != null) {
        ColumnChoicePane(destination, actions)
        return
    }
    Column(
        Modifier.fillMaxWidth().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (destination.isLoading) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text(if (destination.loadingBoards) "Loading boards" else "Loading columns")
            }
        }
        DestinationMenus(destination, actions.importDestination, enabled = !state.importInProgress)
        ToggleRow(
            label = "Map Microsoft Important to High priority",
            checked = destination.mapImportantToHigh,
            enabled = !state.importInProgress,
            onCheckedChange = {
                actions.importDestination(MicrosoftTodoImportDestinationAction.SetMapImportantToHigh(it))
            },
        )
        ToggleRow(
            label = "Preserve dates and reminders",
            checked = destination.preserveDates,
            enabled = !state.importInProgress,
            onCheckedChange = {
                actions.importDestination(MicrosoftTodoImportDestinationAction.SetPreserveDates(it))
            },
        )
        destination.error?.let { error ->
            OperationErrorMessage(
                error,
                OperationErrorActions(retry = actions.retryImportDestination, viewPlans = onViewPlans),
            )
            TextButton(onClick = actions.dismissImportDestinationError) { Text("Dismiss") }
        }
        ImportActions(state, actions)
    }
}

@Composable
private fun ImportActions(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
    ) {
        TextButton(onClick = actions.dismissImportSheet, enabled = !state.importInProgress) { Text("Cancel") }
        Button(
            onClick = actions.confirmImport,
            enabled = state.importDestination.canImport && !state.importInProgress,
        ) {
            Text(
                if (state.validatingImport) {
                    "Checking destination"
                } else if (state.importInProgress) {
                    "Importing"
                } else {
                    "Import"
                },
            )
        }
    }
}

@Composable
private fun ColumnChoicePane(
    destination: MicrosoftTodoImportDestination,
    actions: MicrosoftTodoActions,
) {
    val choices = destination.columnChoices ?: return
    Column(Modifier.fillMaxWidth()) {
        TextButton(
            onClick = { actions.importDestination(MicrosoftTodoImportDestinationAction.Columns(MicrosoftTodoColumnAction.Close)) },
        ) {
            Text("Back to import options")
        }
        ColumnChoiceContent(
            choices,
            ColumnChoiceActions(
                search = {
                    actions.importDestination(
                        MicrosoftTodoImportDestinationAction.Columns(MicrosoftTodoColumnAction.Search(it)),
                    )
                },
                loadMore = { actions.importDestination(MicrosoftTodoImportDestinationAction.Columns(MicrosoftTodoColumnAction.More)) },
                retry = { actions.importDestination(MicrosoftTodoImportDestinationAction.Columns(MicrosoftTodoColumnAction.Retry)) },
            ),
            enabled = !destination.loadingColumns,
            select = { actions.importDestination(MicrosoftTodoImportDestinationAction.Columns(MicrosoftTodoColumnAction.Select(it))) },
        )
    }
}

@Composable
private fun DestinationMenus(
    destination: MicrosoftTodoImportDestination,
    onAction: (MicrosoftTodoImportDestinationAction) -> Unit,
    enabled: Boolean,
) {
    if (destination.workspaceChoices != null) {
        MicrosoftTodoCatalogButtons(destination, onAction, enabled)
    } else {
        LegacyCatalogMenus(destination, onAction, enabled)
    }
    ColumnDestinationMenu(destination, onAction, enabled)
    SelectionMenu(
        model =
            SelectionMenuModel(
                label = "Kanban priority",
                selectedLabel = destination.priority.wireValue,
                placeholder = Priority.NONE.wireValue,
                options = Priority.entries.map { it to it.wireValue },
                enabled = enabled && destination.workspaceId != null && !destination.isLoading,
            ),
        onSelect = { onAction(MicrosoftTodoImportDestinationAction.SelectPriority(it)) },
    )
}

@Composable
private fun LegacyCatalogMenus(
    destination: MicrosoftTodoImportDestination,
    onAction: (MicrosoftTodoImportDestinationAction) -> Unit,
    enabled: Boolean,
) {
    SelectionMenu(
        model =
            SelectionMenuModel(
                label = "Workspace",
                selectedLabel = destination.selectedWorkspace?.name,
                placeholder = "Select workspace",
                options = destination.workspaces.map { it.id to it.name },
                enabled = enabled && !destination.isLoading,
            ),
        onSelect = { onAction(MicrosoftTodoImportDestinationAction.SelectWorkspace(it)) },
    )
    SelectionMenu(
        model =
            SelectionMenuModel(
                label = "Board",
                selectedLabel = destination.selectedBoard?.name,
                placeholder = "Select board",
                options = destination.boards.map { it.id to it.name },
                enabled = enabled && destination.workspaceId != null && !destination.loadingBoards,
            ),
        onSelect = { onAction(MicrosoftTodoImportDestinationAction.SelectBoard(it)) },
    )
}

@Composable
private fun ColumnDestinationMenu(
    destination: MicrosoftTodoImportDestination,
    onAction: (MicrosoftTodoImportDestinationAction) -> Unit,
    enabled: Boolean,
) {
    if (destination.columnChoices != null) {
        OutlinedButton(
            onClick = { onAction(MicrosoftTodoImportDestinationAction.Columns(MicrosoftTodoColumnAction.Open)) },
            enabled = enabled && destination.selectedBoard != null && !destination.loadingColumns,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Column: ${destination.selectedColumn?.columnName ?: "Select column"}") }
        return
    }
    SelectionMenu(
        model =
            SelectionMenuModel(
                label = "Column",
                selectedLabel = destination.selectedColumn?.columnName,
                placeholder = "Select column",
                options = destination.columns.map { it.columnName to it.columnName },
                enabled = enabled && destination.selectedBoard != null && !destination.loadingColumns,
            ),
        onSelect = { onAction(MicrosoftTodoImportDestinationAction.SelectColumn(it)) },
    )
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange,
            ).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun <T> SelectionMenu(
    model: SelectionMenuModel<T>,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = model.enabled && model.options.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("${model.label}: ${model.selectedLabel ?: model.placeholder}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            model.options.forEach { (value, optionLabel) ->
                DropdownMenuItem(
                    text = { Text(optionLabel) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

private data class SelectionMenuModel<T>(
    val label: String,
    val selectedLabel: String?,
    val placeholder: String,
    val options: List<Pair<T, String>>,
    val enabled: Boolean,
)
