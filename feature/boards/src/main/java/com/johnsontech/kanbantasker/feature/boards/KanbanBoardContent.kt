@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun BoardContent(
    state: BoardUiState,
    actions: BoardContentActions,
    navigation: BoardNavigationActions,
    columnActions: BoardColumnActions,
    modifier: Modifier,
) {
    val board = state.read.board ?: return
    var filtersVisible by remember(board.id) { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        BoardHeader(board) {
            val category =
                state.read.headers.items
                    .firstOrNull { it.column.id == state.selectedColumnId }
                    ?.column
                    ?.columnName
                    ?: state.read.headers.items
                        .firstOrNull()
                        ?.defaultCategory
            if (category == null) columnActions.showManager() else navigation.createTask(category)
        }
        BoardSearch(state.search, listOf(state.showArchived, state.sort != BoardTaskSort.MANUAL).count { it }, actions.search) {
            filtersVisible = true
        }
        BoardColumnSelector(state, actions)
        BoardTagColorStatus(state, actions.reads.retryTags)
        WindowedAdaptiveBoard(state, actions, navigation, columnActions, onMoveSheet = { actions.moveTargets.open(it.id) })
    }
    if (state.moveTarget.active) {
        WindowedMoveTaskSheet(state.moveTarget, actions.moveTargets, navigation.viewPlans)
    }
    BoardFilterSheet(filtersVisible, state.showArchived, state.sort, actions.toggleArchived, actions.sort) { filtersVisible = false }
}

@Composable
private fun BoardHeader(
    board: Board,
    onCreateTask: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(board.name, style = MaterialTheme.typography.titleLarge)
            (board.description ?: board.notes)?.takeIf(String::isNotBlank)?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Button(onClick = onCreateTask) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Text("Task")
        }
    }
}

@Composable
private fun BoardTagColorStatus(
    state: BoardUiState,
    onRetry: () -> Unit,
) {
    val error = state.tagColorError ?: return
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Tag colors could not refresh. ${error.message}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onRetry) { RecoveryActionLabel("Retry colors") }
    }
}

@Composable
private fun BoardSearch(
    search: String,
    activeFilterCount: Int,
    onSearch: (String) -> Unit,
    onOpenFilters: () -> Unit,
) {
    OutlinedTextField(
        value = search,
        onValueChange = onSearch,
        label = { Text("Search tasks and tags") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (search.isNotEmpty()) IconButton(onClick = { onSearch("") }) { Icon(Icons.Outlined.Clear, "Clear search") }
                IconButton(onClick = onOpenFilters) {
                    BadgedBox(badge = { if (activeFilterCount > 0) Badge { Text(activeFilterCount.toString()) } }) {
                        Icon(
                            Icons.Outlined.FilterList,
                            if (activeFilterCount ==
                                0
                            ) {
                                "Filter and sort"
                            } else {
                                "Filter and sort, $activeFilterCount active"
                            },
                        )
                    }
                }
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun BoardColumnSelector(
    state: BoardUiState,
    actions: BoardContentActions,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag(BOARD_COLUMN_SELECTOR_TAG),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            FilterChip(
                selected = state.selectedColumnId == null,
                onClick = { actions.selectColumn(null) },
                label = {
                    Text(
                        state.read.headers.matchedTaskCount
                            ?.let { "All $it" } ?: "All",
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
        items(state.read.headers.items, key = { it.column.id }) { row ->
            FilterChip(
                selected = state.selectedColumnId == row.column.id,
                onClick = { actions.selectColumn(row.column.id) },
                label = { Text("${row.column.columnName} ${row.taskCount}") },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}

internal const val BOARD_COLUMN_SELECTOR_TAG = "board-column-selector"

@Composable
@Suppress("LongParameterList")
private fun BoardFilterSheet(
    visible: Boolean,
    showArchived: Boolean,
    sort: BoardTaskSort,
    onToggleArchived: () -> Unit,
    onSort: (BoardTaskSort) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    KanbanModalSheet(
        title = "Filter and sort",
        supportingText = "Control which tasks appear and how they are ordered.",
        expandOnOpen = true,
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 640.dp),
        actions = { TextButton(onClick = onDismiss) { Text("Done") } },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(showArchived, role = Role.Switch) {
                    onToggleArchived()
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Include archived tasks", Modifier.weight(1f))
                Switch(showArchived, onCheckedChange = null)
            }
            Text("Sort", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            BoardTaskSort.entries.forEach { option ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(sort == option, role = Role.RadioButton) {
                        onSort(option)
                    },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = sort == option, onClick = null)
                    Text(option.displayName())
                }
            }
        }
    }
}

internal fun BoardTaskSort.displayName(): String =
    when (this) {
        BoardTaskSort.MANUAL -> "Manual order"
        BoardTaskSort.TITLE -> "Title"
        BoardTaskSort.DUE_DATE -> "Due date"
        BoardTaskSort.PRIORITY -> "Priority"
    }
