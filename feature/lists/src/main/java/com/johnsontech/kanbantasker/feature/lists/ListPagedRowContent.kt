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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions

@Composable
internal fun ListPagedRowContent(
    row: ListPagedRow,
    target: ListPageTarget,
    state: ListsUiState,
    actions: ListActions,
    errors: OperationErrorActions,
) {
    val window = state.paging?.windows?.get(target.listId)
    when (row) {
        is ListPagedRow.Header -> ListPagedHeader(row, target, state, actions)
        is ListPagedRow.Item -> ListPagedItem(row, target, window, state.grouping, actions.paging)
        is ListPagedRow.Group ->
            TextButton(
                onClick = { actions.paging(ListPagedAction.ToggleGroup(target, row.group.key)) },
                modifier = Modifier.fillMaxWidth().semantics { stateDescription = if (row.expanded) "Expanded" else "Collapsed" },
            ) { Text("${if (row.group.isUntagged) "Untagged" else row.group.displayValue} • ${row.group.itemCount} items") }
        is ListPagedRow.Status -> ListPagedStatus(row, target, window, actions, errors)
    }
}

@Composable
private fun ListPagedHeader(
    row: ListPagedRow.Header,
    target: ListPageTarget,
    state: ListsUiState,
    actions: ListActions,
) {
    var archive by remember(target) { mutableStateOf(false) }
    LaunchedEffect(state.listDeleteCompletionVersion) { archive = false }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.list.name,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row {
                    IconButton(
                        onClick = { actions.paging(ListPagedAction.EditList(target)) },
                    ) { Icon(Icons.Outlined.Edit, "Edit ${row.list.name}") }
                    IconButton(onClick = { archive = true }) { Icon(Icons.Outlined.Delete, "Archive ${row.list.name}") }
                    IconButton(
                        onClick = { actions.paging(ListPagedAction.CreateItem(target)) },
                    ) { Icon(Icons.Outlined.Add, "Add item to ${row.list.name}") }
                }
            }
            Text(
                "${row.list.itemCount} items • ${row.list.completedItemCount} completed",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (archive) {
        AlertDialog(
            onDismissRequest = { if (!state.mutating) archive = false },
            title = { Text("Archive list?") },
            text = { Text("Archive ${row.list.name} and its items?") },
            confirmButton = {
                TextButton(onClick = { actions.paging(ListPagedAction.ArchiveList(target)) }, enabled = !state.mutating) { Text("Archive") }
            },
            dismissButton = { TextButton(onClick = { archive = false }, enabled = !state.mutating) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ListPagedItem(
    row: ListPagedRow.Item,
    target: ListPageTarget,
    window: ListVisibleWindowState?,
    grouping: ListGrouping,
    dispatch: (ListPagedAction) -> Unit,
) {
    val items = window?.items
    val index = items?.items?.indexOfFirst { it.id == row.item.id } ?: -1
    val canMove = grouping == ListGrouping.MANUAL && items?.canAdvance == true
    ListItemRow(
        row.item,
        canMoveUp = canMove && (index > 0 || items?.hasEarlier == true),
        canMoveDown = canMove && (index < (items?.items?.lastIndex ?: -1) || items?.hasMore == true),
        actions =
            ListItemRowActions(
                toggle = { dispatch(ListPagedAction.CompleteItem(target, row.item.id, !row.item.isCompleted)) },
                edit = { dispatch(ListPagedAction.EditItem(target, row.item)) },
                delete = { dispatch(ListPagedAction.ArchiveItem(target, row.item.id)) },
                moveUp = { dispatch(ListPagedAction.Move(target, row.item.id, -1)) },
                moveDown = { dispatch(ListPagedAction.Move(target, row.item.id, 1)) },
                convert = { dispatch(ListPagedAction.ConvertItem(target, row.item)) },
            ),
    )
}

@Composable
private fun ListPagedStatus(
    row: ListPagedRow.Status,
    target: ListPageTarget,
    window: ListVisibleWindowState?,
    actions: ListActions,
    errors: OperationErrorActions,
) {
    if (window == null) return
    if (row.group == null && window.tags != null) {
        ListPagedTagStatus(target, window, actions, errors)
        return
    }
    val items = if (row.group == null) window.items else window.groupItems[row.group]
    items ?: return
    ListPagedItemStatus(items, row, target, actions, errors)
}

@Composable
private fun ListPagedTagStatus(
    target: ListPageTarget,
    window: ListVisibleWindowState,
    actions: ListActions,
    errors: OperationErrorActions,
) {
    val tags = requireNotNull(window.tags)
    Text("${tags.groupCount ?: "—"} groups • ${tags.uniqueItemCount ?: "—"} unique items • ${tags.membershipCount ?: "—"} memberships")
    if (window.expansionLimitReached) Text("Up to eight groups can be open. Collapse a group to open another.")
    ListPageControls(
        ListPageControlState(
            tags.loading,
            tags.error,
        ),
        { actions.paging(ListPagedAction.Window(target, it)) },
        errors.viewPlans,
    )
}

@Composable
private fun ListPagedItemStatus(
    items: ListItemPagingState,
    row: ListPagedRow.Status,
    target: ListPageTarget,
    actions: ListActions,
    errors: OperationErrorActions,
) {
    if (items.totalCount == null || items.items.size != items.totalCount) {
        Text(
            "${items.items.size} shown • ${items.totalCount ?: "—"} matching items",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (items.loaded && items.items.isEmpty()) Text("No matching items")
    ListPageControls(
        ListPageControlState(
            items.loading || items.moving,
            items.error,
        ),
        { actions.paging(ListPagedAction.Window(target, it, row.group)) },
        errors.viewPlans,
    )
}
