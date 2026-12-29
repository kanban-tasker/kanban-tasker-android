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
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem

@Composable
fun ColumnScope.BoardChoiceContent(
    state: BoardChoiceState,
    actions: BoardChoiceActions,
    enabled: Boolean = true,
    select: (Int) -> Unit,
) {
    val list = rememberLazyListState()
    val latest by rememberUpdatedState(state)
    val admitted = { latest.matches(state.readerGeneration, state.publication) && latest.workspaceId == state.workspaceId }
    val renderedActions = boardChoiceRenderedActions(actions, admitted)
    OutlinedTextField(
        value = state.query,
        onValueChange = renderedActions.search,
        label = { Text("Search boards") },
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        singleLine = true,
        enabled = enabled,
    )
    BoardChoiceViewportEffect(list, state, actions, enabled)
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list) {
        if (state.hasEarlier) {
            item(key = "earlier") {
                TextButton(onClick = renderedActions.loadEarlier, enabled = enabled && state.canRead()) { Text("Earlier boards") }
            }
        }
        items(state.items, key = { it.id }) { board ->
            BoardChoiceRow(board, enabled && !state.loading) { if (admitted()) select(board.id) }
        }
        item { BoardChoiceFooter(state, renderedActions, enabled) }
    }
}

@Composable
private fun BoardChoiceFooter(
    state: BoardChoiceState,
    actions: BoardChoiceActions,
    enabled: Boolean,
) {
    Column(Modifier.padding(16.dp)) {
        state.totalCount?.let { Text("${state.items.size} shown of $it boards") }
        if (state.canContinue()) TextButton(onClick = actions.loadMore, enabled = enabled && !state.loading) { Text("More boards") }
        BoardChoiceStatus(state)
        if (state.error != null || state.refreshRequired) {
            TextButton(onClick = actions.retry, enabled = enabled && !state.loading) { RecoveryActionLabel("Retry") }
        }
    }
}

@Composable
private fun BoardChoiceRow(
    board: BoardCatalogItem,
    enabled: Boolean,
    select: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(board.name) },
        supportingContent = { board.notesPreview.takeIf(String::isNotBlank)?.let { Text(it) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = select),
    )
}

@Composable
private fun BoardChoiceStatus(state: BoardChoiceState) {
    if (state.loading) Text("Loading boards...")
    if (!state.loading && state.items.isEmpty() && state.error == null) Text("No matching boards.")
    state.error?.let { Text(it.message) }
}

private fun boardChoiceRenderedActions(
    actions: BoardChoiceActions,
    admitted: () -> Boolean,
) = BoardChoiceActions(
    search = { if (admitted()) actions.search(it) },
    loadMore = { if (admitted()) actions.loadMore() },
    retry = { if (admitted()) actions.retry() },
    loadEarlier = { if (admitted()) actions.loadEarlier() },
    observe = actions.observe,
)

private fun BoardChoiceState.canContinue() = hasMore && error == null && !refreshRequired
