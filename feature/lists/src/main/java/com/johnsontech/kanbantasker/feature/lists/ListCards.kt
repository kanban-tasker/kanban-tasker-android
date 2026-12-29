@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions

private data class ListCardCallbacks(
    val editList: () -> Unit,
    val addItem: () -> Unit,
    val editItem: (TaskListItem) -> Unit,
    val convertItem: (TaskListItem) -> Unit,
    val requestDelete: () -> Unit,
)

@Composable
internal fun ListCard(
    list: TaskList,
    state: ListsUiState,
    actions: ListActions,
    onEditList: () -> Unit,
    errorActions: OperationErrorActions,
) {
    var dialogState by remember(list.id) { mutableStateOf<ListCardDialogState>(ListCardDialogState.None) }
    val callbacks =
        ListCardCallbacks(
            editList = onEditList,
            addItem = { actions.itemEditor.openCreate(list.id) },
            editItem = actions.itemEditor.openEdit,
            convertItem = { actions.conversion.open(list.id, it) },
            requestDelete = { dialogState = ListCardDialogState.DeleteList(state.listDeleteCompletionVersion) },
        )
    Card(Modifier.fillMaxWidth()) {
        ListCardContent(
            list = list,
            items = visibleListItems(list.items, state.query, state.showCompleted),
            grouping = state.grouping,
            actions = actions,
            callbacks = callbacks,
        )
    }
    ListCardDialogs(
        list = list,
        uiState = state,
        actions = actions,
        controller =
            ListCardDialogController(
                state = dialogState,
                dismiss = { dialogState = ListCardDialogState.None },
                errorActions = errorActions,
            ),
    )
}

private fun visibleListItems(
    items: List<TaskListItem>,
    query: String,
    showCompleted: Boolean,
): List<TaskListItem> = items.filter { it.matchesFilter(query, showCompleted) }

private fun TaskListItem.matchesFilter(
    query: String,
    showCompleted: Boolean,
): Boolean =
    (showCompleted || !isCompleted) &&
        (query.isBlank() || title.contains(query, true) || tags.orEmpty().contains(query, true))

@Composable
private fun ListCardContent(
    list: TaskList,
    items: List<TaskListItem>,
    grouping: ListGrouping,
    actions: ListActions,
    callbacks: ListCardCallbacks,
) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ListCardHeader(list.name, callbacks)
        if (items.isEmpty()) Text("No matching items", style = MaterialTheme.typography.bodySmall)
        groupedItems(items, grouping).forEach { group ->
            ListItemGroup(list.id, group, grouping, actions, callbacks)
        }
    }
}

@Composable
private fun ListCardHeader(
    name: String,
    callbacks: ListCardCallbacks,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row {
            IconButton(onClick = callbacks.editList) { Icon(Icons.Outlined.Edit, "Edit list") }
            IconButton(onClick = callbacks.requestDelete) { Icon(Icons.Outlined.Delete, "Archive list") }
            IconButton(onClick = callbacks.addItem) { Icon(Icons.Outlined.Add, "Add item") }
        }
    }
}

@Composable
private fun ListItemGroup(
    listId: Int,
    group: Pair<String?, List<TaskListItem>>,
    grouping: ListGrouping,
    actions: ListActions,
    callbacks: ListCardCallbacks,
) {
    val (heading, items) = group
    if (heading != null) Text(heading, style = MaterialTheme.typography.labelLarge)
    items.forEachIndexed { index, item ->
        ListItemRow(
            item = item,
            canMoveUp = grouping == ListGrouping.MANUAL && index > 0,
            canMoveDown = grouping == ListGrouping.MANUAL && index < items.lastIndex,
            actions =
                ListItemRowActions(
                    toggle = { actions.toggleItem(listId, item.id) },
                    edit = { callbacks.editItem(item) },
                    delete = { actions.archiveItem(listId, item.id) },
                    moveUp = { actions.moveItem(listId, item.id, -1) },
                    moveDown = { actions.moveItem(listId, item.id, 1) },
                    convert = { callbacks.convertItem(item) },
                ),
        )
    }
}
