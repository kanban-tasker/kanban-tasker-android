@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.BoardChoiceActions
import com.johnsontech.kanbantasker.core.ui.BoardChoiceContent
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun EditorCatalogButton(
    label: String,
    selected: String,
    enabled: Boolean,
    open: () -> Unit,
) {
    OutlinedButton(
        onClick = open,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall)
                Text(selected, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ExpandMore, contentDescription = null)
        }
    }
}

@Composable
internal fun TaskEditorCatalogSheet(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    val sheet = state.catalogs.sheet ?: return
    val dispatch = { action: TaskEditorCatalogAction -> onAction(TaskEditorAction.Catalog(action)) }
    KanbanModalSheet(
        title =
            if (sheet ==
                TaskEditorCatalogSheet.BOARD
            ) {
                "Select Board"
            } else {
                "Select Column"
            },
        onDismissRequest = { dispatch(TaskEditorCatalogAction.Close) },
    ) {
        if (sheet == TaskEditorCatalogSheet.BOARD) {
            val window = state.catalogs.boards
            BoardChoiceContent(
                window,
                BoardChoiceActions(
                    search = { dispatch(TaskEditorCatalogAction.Search(it)) },
                    loadMore = { dispatch(TaskEditorCatalogAction.Continue(false)) },
                    loadEarlier = { dispatch(TaskEditorCatalogAction.Continue(true)) },
                    retry = { dispatch(TaskEditorCatalogAction.Retry) },
                    observe = {
                        dispatch(
                            TaskEditorCatalogAction.Observe(EditorCatalogViewport(it.id, it.offset, it.readerGeneration, it.publication)),
                        )
                    },
                ),
            ) { dispatch(TaskEditorCatalogAction.Pick(it, window.readerGeneration, window.publication)) }
        } else {
            ColumnChoices(state, dispatch)
        }
    }
}

@Composable
private fun ColumnChoices(
    state: TaskEditorUiState,
    dispatch: (TaskEditorCatalogAction) -> Unit,
) {
    val window = state.catalogs.columns
    val list = rememberLazyListState()
    EditorCatalogViewportEffect(
        list,
        window.items.map { it.id },
        window.generation,
        window.publication,
        window.viewport,
        window.hasEarlier,
    ) {
        dispatch(TaskEditorCatalogAction.Observe(it))
    }
    ColumnSearchField(window.query) { dispatch(TaskEditorCatalogAction.Search(it)) }
    if (state.catalogs.sheet ==
        TaskEditorCatalogSheet.RECURRENCE
    ) {
        TextButton(
            onClick = { dispatch(TaskEditorCatalogAction.Pick(null, window.generation, window.publication)) },
        ) { Text("Same column") }
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), state = list) {
        if (window.hasEarlier) {
            item(key = "earlier") {
                TextButton(
                    onClick = { dispatch(TaskEditorCatalogAction.Continue(true)) },
                    enabled = !window.loading,
                ) { Text("Earlier columns") }
            }
        }
        items(window.items, key = { it.id }) { column ->
            ListItem(
                headlineContent = { Text(column.columnName) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier =
                    Modifier.clickable(
                        enabled =
                            !window.loading && window.error == null,
                        role = Role.Button,
                    ) {
                        dispatch(TaskEditorCatalogAction.Pick(column.id, window.generation, window.publication))
                    },
            )
        }
        item(key = "footer") {
            EditorCatalogFooter(
                window.items.size,
                window.totalCount,
                window.loading,
                window.error?.message,
                window.hasMore,
                { dispatch(TaskEditorCatalogAction.Continue(false)) },
                { dispatch(TaskEditorCatalogAction.Retry) },
            )
        }
    }
}

@Composable
private fun ColumnSearchField(
    query: String,
    search: (String) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = search,
        label = { Text("Search columns") },
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        shape = MaterialTheme.shapes.medium,
        singleLine = true,
    )
}

@Composable
@Suppress("LongParameterList") // Shared footer receives only immutable status and two owned callbacks.
internal fun EditorCatalogFooter(
    shown: Int,
    total: Int?,
    loading: Boolean,
    error: String?,
    more: Boolean,
    next: () -> Unit,
    retry: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        total?.let {
            Text(
                "$shown shown of $it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (loading) Text("Loading...")
        if (!loading && shown == 0 && error == null) Text("No matching choices.")
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = retry, enabled = !loading) { RecoveryActionLabel("Retry") }
        }
        if (more && error == null) TextButton(onClick = next, enabled = !loading) { Text("More") }
    }
}
