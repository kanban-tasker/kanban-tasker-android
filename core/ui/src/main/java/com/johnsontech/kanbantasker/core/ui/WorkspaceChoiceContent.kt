@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun ColumnScope.WorkspaceChoiceContent(
    state: WorkspaceChoiceState,
    selectedId: Int?,
    actions: WorkspaceChoiceActions,
    enabled: Boolean = true,
    select: (Int) -> Unit,
) {
    val list = rememberLazyListState()
    val hasNavigation = state.hasEarlier || state.isAnchoredWindow || state.refreshRequired
    WorkspaceChoiceViewportEffect(list, state, actions, enabled, if (hasNavigation) 1 else 0)
    OutlinedTextField(
        value = state.query,
        onValueChange = actions.search,
        label = { Text("Search workspaces") },
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        singleLine = true,
        enabled = enabled,
    )
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list) {
        if (hasNavigation) {
            item("previous-workspaces") {
                Column {
                    TextButton(onClick = actions.loadEarlier, enabled = enabled && state.hasEarlier && state.workspaceCanRead()) {
                        Text("Previous workspaces")
                    }
                    TextButton(onClick = actions.startOfList, enabled = enabled && !state.loading) { Text("Back to beginning") }
                }
            }
        }
        items(state.items, key = { it.id }) { workspace ->
            ListItem(
                headlineContent = { Text(workspace.name) },
                supportingContent = { Text(if (workspace.id == selectedId) "Current workspace" else workspace.role) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier =
                    Modifier
                        .semantics { selected = workspace.id == selectedId }
                        .clickable(enabled = enabled, role = Role.Button) { select(workspace.id) },
            )
        }
        item { WorkspaceChoiceFooter(state, actions, enabled) }
    }
}

@Composable
private fun WorkspaceChoiceFooter(
    state: WorkspaceChoiceState,
    actions: WorkspaceChoiceActions,
    enabled: Boolean,
) {
    val canInteract = enabled && !state.loading
    Column(Modifier.padding(16.dp)) {
        if (state.loading) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().semantics {
                    contentDescription = "Loading workspaces"
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        if (state.hasMore) {
            TextButton(onClick = actions.loadMore, enabled = enabled && state.workspaceCanRead()) { Text("Next workspaces") }
        }
        state.totalCount?.let { Text("Showing ${state.items.size} of $it workspaces") }
        WorkspaceChoiceStatus(state)
        if (state.error != null || state.refreshRequired) {
            TextButton(onClick = actions.retry, enabled = canInteract) { RecoveryActionLabel("Retry") }
        }
    }
}

@Composable
private fun WorkspaceChoiceStatus(state: WorkspaceChoiceState) {
    if (!state.loading && state.items.isEmpty() && state.error == null) Text("No matching workspaces.")
    state.error?.let { Text(it.message) }
}
