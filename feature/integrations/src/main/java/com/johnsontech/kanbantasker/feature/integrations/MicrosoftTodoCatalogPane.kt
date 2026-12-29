@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.integrations

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.johnsontech.kanbantasker.core.ui.BoardChoiceActions
import com.johnsontech.kanbantasker.core.ui.BoardChoiceContent
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceActions
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceContent

@Composable
internal fun MicrosoftTodoCatalogPane(
    destination: MicrosoftTodoImportDestination,
    onAction: (MicrosoftTodoImportDestinationAction) -> Unit,
) {
    fun dispatch(action: MicrosoftTodoCatalogAction) = onAction(MicrosoftTodoImportDestinationAction.Catalog(action))
    Column(Modifier.fillMaxWidth()) {
        TextButton(onClick = { dispatch(MicrosoftTodoCatalogAction.Close) }) { Text("Back to import options") }
        if (destination.catalogPicker == MicrosoftTodoCatalogPicker.WORKSPACE) {
            destination.workspaceChoices?.let {
                WorkspaceChoiceContent(
                    it,
                    destination.workspaceId,
                    WorkspaceChoiceActions(
                        search = { dispatch(MicrosoftTodoCatalogAction.Search(it)) },
                        loadMore = { dispatch(MicrosoftTodoCatalogAction.More) },
                        retry = { dispatch(MicrosoftTodoCatalogAction.Retry) },
                        loadEarlier = { dispatch(MicrosoftTodoCatalogAction.Earlier) },
                        startOfList = { dispatch(MicrosoftTodoCatalogAction.StartWorkspaces) },
                        observe = { dispatch(MicrosoftTodoCatalogAction.ObserveWorkspace(it)) },
                    ),
                    enabled = !destination.loadingBoards,
                    select = { onAction(MicrosoftTodoImportDestinationAction.SelectWorkspace(it)) },
                )
            }
        } else {
            destination.boardChoices?.let {
                BoardChoiceContent(
                    it,
                    BoardChoiceActions(
                        search = { dispatch(MicrosoftTodoCatalogAction.Search(it)) },
                        loadMore = { dispatch(MicrosoftTodoCatalogAction.More) },
                        retry = { dispatch(MicrosoftTodoCatalogAction.Retry) },
                        loadEarlier = { dispatch(MicrosoftTodoCatalogAction.Earlier) },
                        observe = { dispatch(MicrosoftTodoCatalogAction.Observe(it)) },
                    ),
                    enabled = !destination.loadingBoards,
                    select = { id -> onAction(MicrosoftTodoImportDestinationAction.SelectBoard(id, destination.boardChoices)) },
                )
            }
        }
    }
}

@Composable
internal fun MicrosoftTodoCatalogButtons(
    destination: MicrosoftTodoImportDestination,
    onAction: (MicrosoftTodoImportDestinationAction) -> Unit,
    enabled: Boolean,
) {
    OutlinedButton(
        onClick = {
            onAction(
                MicrosoftTodoImportDestinationAction.Catalog(MicrosoftTodoCatalogAction.Open(MicrosoftTodoCatalogPicker.WORKSPACE)),
            )
        },
        enabled = enabled && !destination.isLoading,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Workspace: ${destination.selectedWorkspace?.name ?: "Select workspace"}")
    }
    OutlinedButton(
        onClick = {
            onAction(
                MicrosoftTodoImportDestinationAction.Catalog(MicrosoftTodoCatalogAction.Open(MicrosoftTodoCatalogPicker.BOARD)),
            )
        },
        enabled = enabled && destination.workspaceId != null && !destination.isLoading,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Board: ${destination.selectedBoard?.name ?: "Select board"}")
    }
}
