@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceContent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KoraWorkspaceSelectionSheet(
    state: KoraUiState,
    actions: KoraActions,
) {
    val choices = state.workspaceChoices
    val selecting = state.workspaceSelectionInProgress
    ModalBottomSheet(
        onDismissRequest = actions.dismissWorkspaceSelector,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            ListItem(
                headlineContent = { Text("Choose workspace") },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                supportingContent = { Text("A new Kora chat uses the selected workspace and its boards.") },
                trailingContent = {
                    if (selecting) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                },
            )
            if (choices != null) {
                WorkspaceChoiceContent(
                    choices,
                    state.workspaceId,
                    actions.workspaceChoices,
                    enabled = !selecting,
                    select = actions.selectWorkspace,
                )
            } else {
                LazyColumn {
                    items(state.workspaces, key = KoraWorkspaceSummary::id) { workspace ->
                        ListItem(
                            headlineContent = { Text(workspace.name) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            supportingContent = {
                                Text(
                                    "${workspace.boardCount} ${if (workspace.boardCount == 1) "board" else "boards"} · " +
                                        "${workspace.listCount} ${if (workspace.listCount == 1) "list" else "lists"}",
                                )
                            },
                            trailingContent = {
                                if (workspace.id == state.workspaceId) {
                                    Icon(Icons.Outlined.Check, contentDescription = "Selected")
                                }
                            },
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !selecting) { actions.selectWorkspace(workspace.id) },
                        )
                    }
                }
            }
        }
    }
}
