@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
fun ColumnScope.ColumnChoiceContent(
    state: ColumnChoiceState,
    actions: ColumnChoiceActions,
    enabled: Boolean = true,
    select: (Int) -> Unit,
) {
    OutlinedTextField(
        value = state.query,
        onValueChange = actions.search,
        label = { Text("Search columns") },
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        singleLine = true,
        enabled = enabled,
    )
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
        items(state.items, key = { it.id }) { column ->
            ListItem(
                headlineContent = { Text(column.columnName) },
                supportingContent = { if (column.isArchive) Text("Archive column — unavailable for import") },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(enabled = enabled && !column.isArchive, role = Role.Button) { select(column.id) },
            )
        }
        item { ColumnChoiceFooter(state, actions, enabled) }
    }
}

@Composable
private fun ColumnChoiceFooter(
    state: ColumnChoiceState,
    actions: ColumnChoiceActions,
    enabled: Boolean,
) {
    Column(Modifier.padding(16.dp)) {
        ScrollPageContinuation(
            "${state.workspaceId}:${state.boardId}:${state.query}:${state.readerGeneration}:" +
                "${state.items.size}:${state.items.lastOrNull()?.id}",
            enabled && state.canContinue(),
            state.loading,
            actions.loadMore,
        )
        if (!state.loading && state.items.isEmpty() && state.error == null) Text("No matching columns.")
        state.error?.let { Text(it.message) }
        if (state.error != null || state.refreshRequired) {
            TextButton(onClick = actions.retry, enabled = enabled && !state.loading) { RecoveryActionLabel("Retry") }
        }
    }
}

private fun ColumnChoiceState.canContinue() = hasMore && error == null && !refreshRequired
