@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.workspaces

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun WorkspacesContent(
    state: WorkspacesUiState,
    actions: WorkspaceActions,
    contentPadding: PaddingValues,
    onEdit: (Workspace) -> Unit,
    errorActions: OperationErrorActions,
) {
    WorkspaceList(state, actions, contentPadding, onEdit, errorActions)
}

@Composable
private fun WorkspaceList(
    state: WorkspacesUiState,
    actions: WorkspaceActions,
    contentPadding: PaddingValues,
    onEdit: (Workspace) -> Unit,
    errorActions: OperationErrorActions,
) {
    val list = rememberLazyListState()
    WorkspaceViewportEffect(state.catalog, list, actions, !state.mutating)
    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(horizontal = 16.dp)
            .testTag("workspaces-list"),
        contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
        state = list,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("search") {
            OutlinedTextField(
                value = state.catalog.query,
                onValueChange = actions.search,
                label = { Text("Search workspaces") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("workspaces-search"),
            )
        }
        item("status") {
            WorkspaceCatalogNavigation(state, actions, errorActions)
        }
        items(state.items, key = Workspace::id) { workspace ->
            WorkspaceRow(
                workspace = workspace,
                selected = workspace.id == state.selectedId,
                actions = workspaceRowActions(workspace, actions, onEdit),
            )
        }
        item("continuation") {
            if (state.catalog.hasMore) {
                TextButton(onClick = actions.loadMore, enabled = !state.catalog.loading && !state.mutating) {
                    Text("Next workspaces")
                }
            }
            if (state.catalog.refreshRequired) {
                TextButton(onClick = actions.refresh, enabled = !state.catalog.loading) { RecoveryActionLabel("Retry") }
            }
        }
    }
}

@Composable
private fun WorkspaceCatalogNavigation(
    state: WorkspacesUiState,
    actions: WorkspaceActions,
    errorActions: OperationErrorActions,
) {
    Column {
        WorkspaceCatalogStatus(state, errorActions)
        if (state.catalog.hasEarlier) {
            TextButton(onClick = actions.loadEarlier, enabled = !state.catalog.loading && !state.mutating) {
                Text("Previous workspaces")
            }
        }
        if (state.catalog.hasStartNavigation()) {
            TextButton(onClick = actions.startOfList, enabled = !state.catalog.loading) {
                Text("Back to beginning")
            }
        }
    }
}

private fun WorkspaceCatalogState.hasStartNavigation(): Boolean = anchorMissing || hasEarlier || isAnchoredWindow || refreshRequired

@Composable
private fun WorkspaceCatalogStatus(
    state: WorkspacesUiState,
    errorActions: OperationErrorActions,
) {
    when {
        state.loading -> LoadingState("Loading workspaces")
        state.error != null -> OperationErrorBanner(state.error, errorActions)
        state.items.isEmpty() -> Text(if (state.catalog.query.isBlank()) "No workspaces" else "No matching workspaces")
        else -> Unit
    }
}

@Composable
private fun WorkspaceRow(
    workspace: Workspace,
    selected: Boolean,
    actions: WorkspaceRowActions,
) {
    val archive = workspace.archivePresentation()
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("workspace-${workspace.id}")
                .semantics { this.selected = selected }
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Switch to ${workspace.name}",
                    onClick = actions.select,
                ),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(workspace.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    workspace.statusText(selected),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (workspace.description.isNotBlank()) Text(workspace.description, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = actions.edit) { Text("Edit") }
                if (workspace.role.equals("Owner", ignoreCase = true)) {
                    TextButton(onClick = actions.export) { Text("Download ZIP") }
                }
            }
            IconButton(onClick = actions.toggleArchived) {
                Icon(archive.icon, contentDescription = archive.contentDescription)
            }
            if (canRequestPermanentDeletion(workspace)) {
                IconButton(onClick = actions.delete) {
                    Icon(Icons.Outlined.DeleteForever, contentDescription = "Permanently delete ${workspace.name}")
                }
            }
        }
    }
}

internal fun canRequestPermanentDeletion(workspace: Workspace): Boolean =
    workspace.archivedAt != null && workspace.role.equals("Owner", ignoreCase = true)

private fun workspaceRowActions(
    workspace: Workspace,
    actions: WorkspaceActions,
    onEdit: (Workspace) -> Unit,
): WorkspaceRowActions =
    WorkspaceRowActions(
        select = { actions.select(workspace.id) },
        edit = { onEdit(workspace) },
        toggleArchived = { actions.toggleArchived(workspace) },
        export = { actions.export(workspace.id) },
        delete = { actions.requestPermanentDeletion(workspace.id) },
    )

private fun WorkspaceActions.toggleArchived(workspace: Workspace) {
    if (workspace.archivedAt == null) archive(workspace.id) else restore(workspace.id)
}

private fun Workspace.statusText(selected: Boolean): String = if (selected) "Current · $role" else role

private fun Workspace.archivePresentation(): WorkspaceArchivePresentation =
    if (archivedAt == null) {
        WorkspaceArchivePresentation(Icons.Outlined.Archive, "Archive")
    } else {
        WorkspaceArchivePresentation(Icons.Outlined.Restore, "Restore")
    }

private data class WorkspaceRowActions(
    val select: () -> Unit,
    val edit: () -> Unit,
    val toggleArchived: () -> Unit,
    val export: () -> Unit,
    val delete: () -> Unit,
)

private data class WorkspaceArchivePresentation(
    val icon: ImageVector,
    val contentDescription: String,
)
