@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun WindowedMoveTaskSheet(
    state: MoveTargetUiState,
    actions: MoveTargetActions,
    onViewPlans: () -> Unit,
) {
    val task = state.task ?: return
    KanbanModalSheet(
        title = "Move ${task.title}",
        supportingText = "Choose a column and an accessible position.",
        onDismissRequest = actions.close,
        modifier = Modifier.widthIn(max = 640.dp),
        expandOnOpen = true,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            LazyRow(
                Modifier.testTag("move-target-columns"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                items(state.headers.items, key = { it.column.id }) { row ->
                    FilterChip(
                        selected = state.targetColumnId == row.column.id,
                        onClick = { actions.select(row.column.id, state.generation) },
                        enabled = state.canSelect,
                        label = { Text(row.column.columnName) },
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (state.headers.hasEarlier) {
                    TextButton(onClick = {
                        actions.headers(true, state.generation)
                    }, enabled = state.canSelect) { Text("Previous columns") }
                }
                if (state.headers.hasMore) {
                    TextButton(onClick = {
                        actions.headers(false, state.generation)
                    }, enabled = state.canSelect) { Text("More columns") }
                }
            }
            MoveTargetFeedback(state, actions, onViewPlans)
            if (state.targetColumnId != null) MoveWindowPositions(state, actions)
        }
    }
}

@Composable
private fun MoveWindowPositions(
    state: MoveTargetUiState,
    actions: MoveTargetActions,
) {
    val list = rememberLazyListState()
    val window = state.target
    val token = state.targetToken
    BoardTaskWindowViewportEffect(
        window,
        list,
        BoardTaskWindowCallbacks(
            viewport = { actions.viewport(it, token) },
            previous = { actions.tasks(true, token) },
            more = { actions.tasks(false, token) },
            retry = { actions.refresh(state.generation) },
        ),
    )
    LazyColumn(Modifier.height(360.dp).testTag("move-target-positions"), state = list) {
        if (!window.loaded) item { Text("Loading positions…") }
        items(window.items.filterNot { it.id == state.task?.id }, key = { it.id }) { other ->
            TextButton(onClick = {
                actions.move(state.intent(before = other.id))
            }, enabled = state.ready) {
                Text("Move before ${other.title}")
            }
            TextButton(onClick = {
                actions.move(state.intent(after = other.id))
            }, enabled = state.ready) {
                Text("Move after ${other.title}")
            }
        }
        if (window.loaded && window.totalCount == 0 && state.sourceColumn?.id != state.targetColumnId) {
            item {
                TextButton(onClick = {
                    actions.move(state.intent())
                }, enabled = state.ready) { Text("Move to empty column") }
            }
        }
    }
}

private fun MoveTargetUiState.intent(
    before: Int? = null,
    after: Int? = null,
) = MoveTargetIntent(requireNotNull(task).id, requireNotNull(targetColumnId), before, after, generation, targetToken)

@Composable
private fun MoveTargetFeedback(
    state: MoveTargetUiState,
    actions: MoveTargetActions,
    onViewPlans: () -> Unit,
) {
    state.error?.let {
        OperationErrorBanner(
            it,
            OperationErrorActions(retry = { actions.refresh(state.generation) }, viewPlans = onViewPlans),
        )
    }
    if (!state.canSelect || state.ready) return
    if (state.source.loaded && state.target.loaded) {
        Text("Positions changed. Refresh them before choosing a move.")
        TextButton(onClick = { actions.refresh(state.generation) }) { RecoveryActionLabel("Refresh positions") }
    }
}

internal fun windowCallbacks(
    columnId: Int,
    token: Long?,
    actions: BoardReadActions,
): BoardTaskWindowCallbacks =
    BoardTaskWindowCallbacks(
        viewport = { if (token != null) actions.viewport(columnId, token, it) },
        previous = { if (token != null) actions.tasks(columnId, token, true) },
        more = { if (token != null) actions.tasks(columnId, token, false) },
        retry = { if (token != null) actions.retryTasks(columnId, token) },
    )
