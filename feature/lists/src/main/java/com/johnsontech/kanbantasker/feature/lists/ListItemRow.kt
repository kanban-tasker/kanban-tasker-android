@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Transform
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.TaskListItem
import java.time.ZoneId

@Composable
internal fun ListItemRow(
    item: TaskListItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    actions: ListItemRowActions,
) {
    var menuExpanded by remember(item.id) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(item.isCompleted, onCheckedChange = { actions.toggle() })
        ListItemSummary(item, Modifier.weight(1f).padding(vertical = 8.dp))
        Box {
            IconButton(onClick = { menuExpanded = true }) { Icon(Icons.Outlined.MoreVert, "Item actions") }
            ListItemActionsMenu(
                expanded = menuExpanded,
                movePermissions = ListItemMovePermissions(canMoveUp, canMoveDown),
                onDismiss = { menuExpanded = false },
                actions = actions,
            )
        }
    }
}

@Composable
private fun ListItemSummary(
    item: TaskListItem,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(item.title, textDecoration = if (item.isCompleted) TextDecoration.LineThrough else null)
        item.tags?.takeIf(String::isNotBlank)?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item.dueAt?.let {
            Text(
                "Due ${it.value.atZone(ZoneId.systemDefault()).toLocalDate()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!item.recurrenceKind.equals("None", true)) {
            Text("Repeats every ${item.recurrenceInterval} ${item.recurrenceKind}", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ListItemActionsMenu(
    expanded: Boolean,
    movePermissions: ListItemMovePermissions,
    onDismiss: () -> Unit,
    actions: ListItemRowActions,
) {
    val select: (() -> Unit) -> Unit = { action ->
        onDismiss()
        action()
    }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        ListItemAction("Move up", Icons.Outlined.KeyboardArrowUp, movePermissions.canMoveUp) { select(actions.moveUp) }
        ListItemAction("Move down", Icons.Outlined.KeyboardArrowDown, movePermissions.canMoveDown) { select(actions.moveDown) }
        ListItemAction("Edit", Icons.Outlined.Edit) { select(actions.edit) }
        ListItemAction("Convert to task", Icons.Outlined.Transform) { select(actions.convert) }
        ListItemAction("Archive", Icons.Outlined.Delete) { select(actions.delete) }
    }
}

private data class ListItemMovePermissions(
    val canMoveUp: Boolean,
    val canMoveDown: Boolean,
)

@Composable
private fun ListItemAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
        enabled = enabled,
        leadingIcon = { Icon(icon, null) },
    )
}
