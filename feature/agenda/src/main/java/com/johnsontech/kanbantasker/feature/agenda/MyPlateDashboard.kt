@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowSizePolicy
import com.johnsontech.kanbantasker.core.ui.TaskCardContextVariant
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardOptions

@Composable
internal fun MyPlateDashboard(
    state: MyPlateUiState,
    actions: MyPlateActions,
) {
    val presentation = state.presentation
    val list = rememberMyPlateListState(state)
    MyPlateViewportEffect(list, state, actions)
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("my-plate-task-list"),
        contentPadding = PaddingValues(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("my-plate-hero") { MyPlateHero(presentation, actions.quickTask.request, state.queryChanging, state.pagedContent != null) }
        item("my-plate-workspace") { MyPlateWorkspaceContext(state, actions.workspace.openSelector) }
        if (!state.queryChanging) item("my-plate-metrics") { MyPlateMetricsRow(presentation.metrics) }
        item("my-plate-search") { MyPlateSearch(state.query, actions.setQuery) }
        item("my-plate-controls") { MyPlateControls(state, actions) }
        if (state.filters.activeCount > 0) {
            item("my-plate-active-filters") { MyPlateActiveFilters(state, actions) }
        }
        if (state.queryChanging) {
            item(
                "my-plate-updating",
            ) { Text(if (state.refreshing) "Updating results…" else "Results could not be updated. Refresh to retry.") }
        } else if (presentation.isEmpty) {
            item("my-plate-empty") { MyPlateEmpty(presentation.totalCount, state.query, state.filters.activeCount) }
        } else {
            myPlatePreviousGroups(state, actions)
            if (state.pagedContent?.headerPosition?.hasEarlier == true) {
                item("my-plate-leading-runway") {
                    Spacer(
                        Modifier.height(
                            list.layoutInfo.viewportSize.height
                                .coerceAtLeast(44)
                                .dp / androidx.compose.ui.platform.LocalDensity.current.density,
                        ),
                    )
                }
            }
            presentation.groups.forEach { group ->
                myPlateGroup(group, actions, state)
            }
        }
        myPlateMoreGroups(state, actions)
        if (state.pagedContent?.headerPosition?.hasMore == true) {
            item("my-plate-trailing-runway") {
                Spacer(
                    Modifier.height(
                        list.layoutInfo.viewportSize.height
                            .coerceAtLeast(44)
                            .dp / androidx.compose.ui.platform.LocalDensity.current.density,
                    ),
                )
            }
        }
        item("my-plate-bottom-space") {
            Spacer(Modifier.padding(bottom = 20.dp))
        }
    }
}

@Composable
private fun MyPlateHero(
    presentation: MyPlatePresentation,
    onCreateTask: () -> Unit,
    updating: Boolean = false,
    paged: Boolean = false,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Work across your commitments", style = MaterialTheme.typography.headlineSmall)
            Text(
                if (updating) {
                    "Updating task counts…"
                } else {
                    val noun = if (presentation.visibleCount == 1) "task" else "tasks"
                    val status =
                        if (paged) {
                            if (presentation.visibleCount == 1) "matches" else "match"
                        } else {
                            "visible"
                        }
                    "${presentation.visibleCount} $noun $status"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(onClick = onCreateTask) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Text("Task", Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun MyPlateWorkspaceContext(
    state: MyPlateUiState,
    onClick: () -> Unit,
) {
    val selectedName = state.selectedWorkspace?.name ?: "Choose a workspace"
    AgendaWorkspaceContextCard(
        headline = if (state.allWorkspaces) "All workspaces" else selectedName,
        supporting =
            if (state.allWorkspaces) {
                "My Plate scope only · Current workspace remains $selectedName"
            } else {
                "Current workspace"
            },
        onClick = onClick,
    )
}

@Composable
private fun MyPlateMetricsRow(metrics: MyPlateMetrics) {
    val values = listOf("Open" to metrics.open, "Overdue" to metrics.overdue, "High" to metrics.high)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { (label, count) -> MyPlateMetric(label, count, Modifier.weight(1f)) }
    }
}

@Composable
private fun MyPlateMetric(
    label: String,
    count: Int,
    modifier: Modifier,
) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp)) {
            Text(count.toString(), style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MyPlateSearch(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Search tasks") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                }
            }
        },
        singleLine = true,
    )
}

@Composable
private fun MyPlateControls(
    state: MyPlateUiState,
    actions: MyPlateActions,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widthClass = AdaptiveWindowSizePolicy.widthClass(maxWidth)
        if (MyPlateLayoutPolicy.showsInlineGrouping(widthClass)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MyPlateFilterButton(state.filters.activeCount, actions.filters.open)
                MyPlateInlineGrouping(state.grouping, actions.setGrouping)
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MyPlateFilterButton(state.filters.activeCount, actions.filters.open)
                MyPlateCompactGrouping(state.grouping, actions.setGrouping)
            }
        }
    }
}

@Composable
private fun MyPlateFilterButton(
    activeCount: Int,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick) {
        Icon(Icons.Outlined.FilterAlt, contentDescription = null)
        Text("Filters ($activeCount)", Modifier.padding(start = 6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyPlateInlineGrouping(
    selected: MyPlateGrouping,
    onSelect: (MyPlateGrouping) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Group by", modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
        MyPlateGrouping.entries.forEach { grouping ->
            FilterChip(
                selected = grouping == selected,
                onClick = { onSelect(grouping) },
                label = { Text(grouping.label) },
            )
        }
    }
}

@Composable
private fun MyPlateCompactGrouping(
    selected: MyPlateGrouping,
    onSelect: (MyPlateGrouping) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text("Group: ${selected.label}")
            Icon(Icons.Outlined.ExpandMore, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MyPlateGrouping.entries.forEach { grouping ->
                DropdownMenuItem(
                    text = { Text(grouping.label) },
                    onClick = {
                        expanded = false
                        onSelect(grouping)
                    },
                )
            }
        }
    }
}

@Composable
private fun MyPlateActiveFilters(
    state: MyPlateUiState,
    actions: MyPlateActions,
) {
    val boardLabel =
        state.filters.board?.let { selected ->
            state.presentation.boardOptions
                .firstOrNull { it.identity == selected }
                ?.displayName ?: "Selected board"
        }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        boardLabel?.let { MyPlateRemovableFilter(it, "Remove board filter", actions.filters.removeBoard) }
        if (state.filters.priority != MyPlatePriorityFilter.ANY) {
            MyPlateRemovableFilter(
                state.filters.priority.label,
                "Remove priority filter",
                actions.filters.removePriority,
            )
        }
        if (state.filters.includeArchived) {
            MyPlateRemovableFilter("Archived included", "Exclude archived tasks", actions.filters.removeArchived)
        }
    }
}

@Composable
private fun MyPlateRemovableFilter(
    label: String,
    contentDescription: String,
    onRemove: () -> Unit,
) {
    FilterChip(
        selected = true,
        onClick = onRemove,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = contentDescription) },
    )
}

private fun LazyListScope.myPlateGroup(
    group: MyPlateTaskGroup,
    actions: MyPlateActions,
    state: MyPlateUiState,
) {
    item("group-header-${group.identity.stableKey}") {
        Text(
            "${group.title} · ${group.totalCount}",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    myPlatePreviousTasks(group, actions, state)
    items(
        count = group.tasks.size,
        key = { index -> "${group.identity.stableKey}:${group.tasks[index].identity.stableKey}" },
    ) { index ->
        val item = group.tasks[index]
        TaskSummaryCard(
            task = item.task,
            actions =
                TaskSummaryCardActions(open = {
                    item.target?.let { target ->
                        actions.openTask(group.identity.value, target, state.readerGeneration)
                    }
                }),
            options =
                TaskSummaryCardOptions(
                    variant = TaskCardContextVariant.MY_PLATE,
                    useCatalogTagColors = false,
                ),
        )
    }
    myPlateGroupControls(group, actions)
    myPlateGroupContinuation(group, actions, state)
}
