@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.feature.integrations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoTask
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowSizePolicy
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowWidthClass
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun MicrosoftTodoBrowseContent(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        ConnectedAccountSummary(state)
        state.message?.let {
            Text(
                it,
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        OutlinedTextField(
            value = state.filters.search,
            onValueChange = actions.updateSearch,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            placeholder = { Text("Search tasks, lists, and categories") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (state.filters.search.isNotEmpty()) {
                    IconButton(onClick = { actions.updateSearch("") }) {
                        Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
        )
        ListAndFilterControls(state, actions)
        ActiveFilterChips(state, actions)
        TodoTaskList(state, actions, Modifier.weight(1f))
    }
}

@Composable
private fun ConnectedAccountSummary(state: MicrosoftTodoUiState) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(state.status?.accountName.orEmpty(), style = MaterialTheme.typography.titleSmall)
        Text(
            state.status?.message?.takeIf(String::isNotBlank) ?: "Microsoft To Do is connected.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ListAndFilterControls(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        val expanded = AdaptiveWindowSizePolicy.widthClass(maxWidth) != AdaptiveWindowWidthClass.COMPACT
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (expanded) {
                ExpandedListSelector(state, actions, Modifier.weight(1f))
            } else {
                OutlinedButton(onClick = actions.openListPicker, modifier = Modifier.weight(1f)) {
                    Text(state.selectedListName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            OutlinedButton(onClick = actions.openFilterSheet) {
                Icon(Icons.Outlined.FilterList, contentDescription = null)
                Text(if (state.activeFilterCount == 0) "Filters" else "Filters ${state.activeFilterCount}")
            }
        }
    }
}

@Composable
private fun ExpandedListSelector(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
    modifier: Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text("List: ${state.selectedListName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("All lists") },
                onClick = {
                    expanded = false
                    actions.selectList(null)
                },
            )
            state.snapshot?.lists.orEmpty().forEach { list ->
                DropdownMenuItem(
                    text = { Text(list.displayName) },
                    onClick = {
                        expanded = false
                        actions.selectList(list.externalListId)
                    },
                )
            }
        }
    }
}

@Composable
private fun ActiveFilterChips(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
) {
    if (state.activeFilterCount == 0) return
    LazyRow(
        contentPadding =
            androidx.compose.foundation.layout
                .PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.filters.today) item { RemovableFilterChip("Today", actions.toggleToday) }
        if (state.filters.important) item { RemovableFilterChip("Important", actions.toggleImportant) }
        if (state.filters.planned) item { RemovableFilterChip("Planned", actions.togglePlanned) }
        if (state.filters.showCompleted) item { RemovableFilterChip("Show completed", actions.toggleShowCompleted) }
    }
}

@Composable
private fun RemovableFilterChip(
    label: String,
    onRemove: () -> Unit,
) {
    FilterChip(
        selected = true,
        onClick = onRemove,
        label = { Text(label) },
        trailingIcon = { Icon(Icons.Outlined.Clear, contentDescription = "Remove $label filter") },
    )
}

@Composable
private fun TodoTaskList(
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
    modifier: Modifier,
) {
    val tasks = state.visibleTasks
    Column(modifier) {
        Text(
            "${tasks.size} visible task${if (tasks.size == 1) "" else "s"}",
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
        )
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(tasks, key = { "${it.externalListId}:${it.externalTaskId}" }) { task ->
                TodoTaskCard(task, state, actions)
            }
            if (tasks.isEmpty()) {
                item {
                    Text(
                        "No Microsoft To Do tasks match these filters.",
                        Modifier.fillMaxWidth().padding(24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun TodoTaskCard(
    task: MicrosoftTodoTask,
    state: MicrosoftTodoUiState,
    actions: MicrosoftTodoActions,
) {
    val key = MicrosoftTodoTaskKey(task.externalListId, task.externalTaskId)
    val completed = state.completionOverrides[key] ?: task.status.equals("completed", true)
    val selected = key in state.selected
    OutlinedCard(
        onClick = {
            if (state.selectionMode) {
                actions.toggleSelection(task.externalListId, task.externalTaskId)
            } else {
                actions.showDetails(task.externalListId, task.externalTaskId)
            }
        },
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
        colors =
            CardDefaults.outlinedCardColors(
                containerColor =
                    if (selected && state.selectionMode) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
            ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(
                checked = if (state.selectionMode) selected else completed,
                onCheckedChange = {
                    if (state.selectionMode) {
                        actions.toggleSelection(task.externalListId, task.externalTaskId)
                    } else {
                        actions.setCompletion(task.externalListId, task.externalTaskId, it)
                    }
                },
            )
            Column(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    task.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (completed) TextDecoration.LineThrough else null,
                )
                Text(task.externalListName, style = MaterialTheme.typography.labelMedium)
                TodoTaskFacts(task)
            }
            if (!state.selectionMode) {
                TodoTaskOverflow(task, actions)
            }
        }
    }
}

@Composable
private fun TodoTaskOverflow(
    task: MicrosoftTodoTask,
    actions: MicrosoftTodoActions,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Outlined.MoreVert, contentDescription = "Actions for ${task.title}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Import to Kanban") },
                onClick = {
                    expanded = false
                    actions.requestSingleImport(task.externalListId, task.externalTaskId)
                },
            )
        }
    }
}

@Composable
internal fun TodoTaskFacts(task: MicrosoftTodoTask) {
    val facts =
        buildList {
            if (task.importance.equals("high", true)) add("Important")
            task.dueAt?.let { add("Due ${it.localizedLabel()}") }
            task.startAt?.let { add("Starts ${it.localizedLabel()}") }
            task.reminderAt?.let { add("Reminder ${it.localizedLabel()}") }
            if (task.checklistCount > 0) add("Checklist ${task.completedChecklistCount}/${task.checklistCount}")
            task.categories
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                ?.takeIf(List<String>::isNotEmpty)
                ?.let { add(it.joinToString(prefix = "Categories: ")) }
        }
    if (facts.isNotEmpty()) Text(facts.joinToString(" | "), style = MaterialTheme.typography.labelSmall)
}

internal fun InstantValue.localizedLabel(): String = MICROSOFT_TODO_DATE_FORMATTER.format(value)

internal fun String.readableValue(): String =
    replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .replaceFirstChar { character -> character.titlecase(Locale.getDefault()) }

private val MICROSOFT_TODO_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter
        .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(Locale.getDefault())
        .withZone(ZoneId.systemDefault())
