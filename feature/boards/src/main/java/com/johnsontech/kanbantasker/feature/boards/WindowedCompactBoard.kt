@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.ui.BoardTaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardOptions

@Composable
@Suppress("LongParameterList")
internal fun WindowedCompactBoard(
    columns: List<BoardColumnSummary>,
    state: BoardUiState,
    actions: BoardContentActions,
    navigation: BoardNavigationActions,
    columnActions: BoardColumnActions,
    onMoveSheet: (BoardTaskSummary) -> Unit,
    viewport: BoardRouteViewportState,
) {
    val list = rememberBoardHeaderListState(columns, viewport)
    BoardHeaderViewportEffect(list, columns, state, actions.reads, viewport::rememberHeader)
    LazyColumn(
        Modifier.fillMaxSize().testTag("board-list"),
        state = list,
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(columns, key = { it.column.id }) { row ->
            CompactWindow(row, state, actions, navigation, columnActions, onMoveSheet, viewport)
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun CompactWindow(
    row: BoardColumnSummary,
    state: BoardUiState,
    actions: BoardContentActions,
    navigation: BoardNavigationActions,
    columnActions: BoardColumnActions,
    onMoveSheet: (BoardTaskSummary) -> Unit,
    viewport: BoardRouteViewportState,
) {
    val column = row.column
    val expanded = viewport.column(column.id).expanded
    val entry = restoredBoardColumnEntry(state, viewport, column.id, actions.reads)
    val window = BoardPendingPresentation.window(row, entry?.window ?: BoardTaskWindowState(), state.moveOverlays)
    val list = rememberBoardTaskWindowListState(entry, viewport, column.id)
    val reorder = BoardPresentationPolicy.canDirectReorder(state.search, state.sort, state.showArchived)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CompactColumnHeader(
            column,
            BoardPendingPresentation.header(row, state.moveOverlays).taskCount,
            column.id in state.collapsedColumns,
            reorder,
            BoardPresentationPolicy.reorderDisabledReason(state.search, state.sort, state.showArchived),
            onToggle = { actions.toggleColumn(column.id) },
            onCreateTask = { navigation.createTask(column.columnName) },
            onEditColumn = { columnActions.edit(column) },
            onDeleteColumn = { columnActions.delete(column.id) },
            onReorderTasks = { actions.showTaskReorder(column.id) },
        )
        if (column.id !in state.collapsedColumns) {
            CompactWindowTasks(window, expanded, list, row, entry, state, actions, navigation.openTask, onMoveSheet, viewport)
            if (row.taskCount > 8 || window.hasEarlier || window.hasMore) {
                TextButton(
                    onClick = { viewport.toggleExpanded(column.id) },
                ) { Text(if (expanded) "Show less" else "Show all ${row.taskCount}") }
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun CompactWindowTasks(
    window: BoardTaskWindowState,
    expanded: Boolean,
    list: LazyListState,
    row: BoardColumnSummary,
    entry: BoardTaskWindowEntry?,
    state: BoardUiState,
    actions: BoardContentActions,
    onOpen: (Int) -> Unit,
    onMoveSheet: (BoardTaskSummary) -> Unit,
    viewport: BoardRouteViewportState,
) {
    if (expanded) {
        Column(Modifier.height(440.dp)) {
            WindowedColumnTasks(
                window,
                list,
                windowCallbacks(row.column.id, entry?.token, actions.reads).rememberIn(viewport, row.column.id),
                BoardTaskWindowInteractions(onOpen, onMoveSheet, { _, _, _ -> }, {}, {}, {}),
                state.tagCatalog,
                state.pendingTaskIds,
                false,
            )
        }
    } else {
        if (!window.loaded && window.items.isEmpty()) Text("Loading cards…")
        window.items.take(8).forEach { task ->
            BoardTaskSummaryCard(
                task,
                modifier = Modifier.graphicsLayer { alpha = if (task.id in state.pendingTaskIds) .62f else 1f },
                actions =
                    TaskSummaryCardActions(
                        open = { onOpen(task.id) },
                        openOverflow = { onMoveSheet(task) },
                        additionalAccessibilityActions = summaryMoveAccessibilityActions(task, onMoveSheet),
                    ),
                options = TaskSummaryCardOptions(tagCatalog = state.tagCatalog),
            )
        }
        BoardTaskWindowFailure(window) { entry?.let { actions.reads.retryTasks(row.column.id, it.token) } }
    }
}
