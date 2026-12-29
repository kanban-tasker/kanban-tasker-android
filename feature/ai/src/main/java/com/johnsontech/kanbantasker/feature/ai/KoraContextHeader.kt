@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun KoraContextHeader(
    state: KoraUiState,
    actions: KoraActions,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(2.dp)) {
            KoraWorkspaceContextRow(state, actions.openWorkspaceSelector)
            KoraBoardContextRow(state, actions.selectBoard, actions.openBoardChoices)
        }
    }
}

@Composable
private fun KoraWorkspaceContextRow(
    state: KoraUiState,
    openWorkspaceSelector: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = state.canSelectWorkspace, onClick = openWorkspaceSelector),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.Business, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(state.workspaceName ?: "Current workspace", style = MaterialTheme.typography.labelLarge)
            Text(
                workspaceSummary(state),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            state.canSelectWorkspace -> Icon(Icons.Outlined.KeyboardArrowDown, "Choose workspace")
            state.boardContextLocked -> Icon(Icons.Outlined.Lock, "Conversation context locked")
        }
    }
}

@Composable
private fun KoraBoardContextRow(
    state: KoraUiState,
    selectBoard: (Int?) -> Unit,
    openBoardChoices: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.boardContextLocked) {
            LockedBoardContext(boardContextLabel(state.selectedBoardId, state.boards))
        } else {
            OutlinedButton(onClick = {
                if (state.boardChoices != null) openBoardChoices() else expanded = true
            }, enabled = !state.busy && !state.loading) {
                Text(boardContextLabel(state.selectedBoardId, state.boards), Modifier.padding(horizontal = 4.dp))
                Icon(Icons.Outlined.KeyboardArrowDown, null)
            }
        }
        if (state.boardChoices == null) BoardContextMenu(state, expanded, { expanded = false }, selectBoard)
        Spacer(Modifier.weight(1f))
        if (LocalCommerceVisible.current) Text(koraCreditLabel(state.displayedCredits), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun LockedBoardContext(label: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text("Locked", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun BoardContextMenu(
    state: KoraUiState,
    expanded: Boolean,
    dismiss: () -> Unit,
    selectBoard: (Int?) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = dismiss) {
        DropdownMenuItem(
            text = { Text("All boards") },
            onClick = {
                selectBoard(null)
                dismiss()
            },
        )
        state.boards.forEach { board ->
            DropdownMenuItem(
                text = { Text(board.name) },
                onClick = {
                    selectBoard(board.id)
                    dismiss()
                },
            )
        }
    }
}

private fun workspaceSummary(state: KoraUiState): String {
    val workspace = state.selectedWorkspace
    if (workspace == null && state.boardChoices != null) return "Choose a board or use All boards"
    val boardCount = workspace?.boardCount ?: state.boards.size
    val listCount = workspace?.listCount
    val boards = "$boardCount ${if (boardCount == 1) "board" else "boards"}"
    return listCount?.let { "$boards · $it ${if (it == 1) "list" else "lists"}" } ?: boards
}
