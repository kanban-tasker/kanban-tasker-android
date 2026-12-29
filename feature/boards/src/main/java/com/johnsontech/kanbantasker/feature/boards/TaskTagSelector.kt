@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet

@Composable
internal fun SelectedTaskTags(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Tags", style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = { onAction(TaskEditorAction.Tags(TaskEditorTagAction.Open)) }) { Text("Select tags") }
        }
        if (state.selectedTagNames.isEmpty()) {
            Text(
                "No tags selected",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                state.selectedTagNames.forEach { name ->
                    InputChip(
                        selected = true,
                        onClick = { onAction(TaskEditorAction.Tags(TaskEditorTagAction.Remove(name, state.catalogs.binding))) },
                        label = { Text(name) },
                        trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Remove $name") },
                    )
                }
            }
        }
    }
}

@Composable
internal fun TaskTagSelectionSheet(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    if (!state.tagSelectorOpen) return
    KanbanModalSheet(
        title = "Select tags",
        supportingText = "Choose tags from this workspace.",
        onDismissRequest = { onAction(TaskEditorAction.Tags(TaskEditorTagAction.Close)) },
        modifier = Modifier.widthIn(max = 640.dp),
        actions = {
            TextButton(onClick = { onAction(TaskEditorAction.Tags(TaskEditorTagAction.Close)) }) { Text("Done") }
        },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TagSearchField(state.catalogs.tags.query, onAction)
            TagOptions(state, onAction)
        }
    }
}

@Composable
private fun TagSearchField(
    query: String,
    onAction: (TaskEditorAction) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = { onAction(TaskEditorAction.Tags(TaskEditorTagAction.Search(it))) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Search tags") },
        singleLine = true,
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onAction(TaskEditorAction.Tags(TaskEditorTagAction.Search(""))) }) {
                    Icon(Icons.Outlined.Clear, contentDescription = "Clear tag search")
                }
            }
        },
    )
}

@Composable
private fun TagOptions(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    val window = state.catalogs.tags
    val list = rememberLazyListState()
    val dispatch = { action: TaskEditorTagAction -> onAction(TaskEditorAction.Tags(action)) }
    EditorCatalogViewportEffect(
        list,
        window.items.map {
            it.id
        },
        window.generation,
        window.publication,
        window.viewport,
        window.hasEarlier,
    ) { dispatch(TaskEditorTagAction.Observe(it)) }
    LazyColumn(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp),
        state = list,
    ) {
        if (window.hasEarlier) {
            item(key = "earlier") {
                TextButton(onClick = { dispatch(TaskEditorTagAction.Continue(true)) }, enabled = !window.loading) { Text("Earlier tags") }
            }
        }
        items(window.items, key = { it.id }) { tag ->
            ListItem(
                headlineContent = { Text(tag.name) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    Checkbox(
                        checked = TaskEditorTagSelectionPolicy.isSelected(state.selectedTagNames, tag.name),
                        onCheckedChange = null,
                    )
                },
                modifier =
                    Modifier.clickable(enabled = !window.loading && window.error == null, role = Role.Checkbox) {
                        dispatch(TaskEditorTagAction.Pick(tag.id, window.generation, window.publication))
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
                { dispatch(TaskEditorTagAction.Continue(false)) },
                { dispatch(TaskEditorTagAction.Retry) },
            )
        }
    }
}
