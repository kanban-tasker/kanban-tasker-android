@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.johnsontech.kanbantasker.core.model.KanbanTask

internal fun calendarRowKey(
    task: KanbanTask,
    workspaceId: Int?,
) = "selected-day-task-${task.workspaceId ?: workspaceId}-${task.boardId}-${task.id}"

@Composable
internal fun CalendarViewportEffect(
    list: LazyListState,
    state: CalendarUiState,
    rememberViewport: (Int, Int) -> Unit,
    previous: () -> Unit,
    next: () -> Unit,
) {
    val latest = rememberUpdatedState(state)
    val remember = rememberUpdatedState(rememberViewport)
    val backward = rememberUpdatedState(previous)
    val forward = rememberUpdatedState(next)
    LaunchedEffect(list) {
        var claimed: String? = null
        snapshotFlow { latest.value to list.layoutInfo.visibleItemsInfo }
            .collect { (current, visible) ->
                val reading = calendarViewportReading(current, visible) ?: return@collect
                remember.value(reading.taskId, reading.offset)
                if (reading.direction != 0 && reading.claim != claimed) {
                    claimed = reading.claim
                    if (reading.direction < 0) backward.value() else forward.value()
                }
            }
    }
}

private data class CalendarViewportReading(
    val taskId: Int,
    val offset: Int,
    val direction: Int,
    val claim: String,
)

private fun calendarViewportReading(
    state: CalendarUiState,
    visible: List<LazyListItemInfo>,
): CalendarViewportReading? {
    val content = state.pagedContent?.takeIf { it.date == state.selectedDate } ?: return null
    val rows = content.page.items
    val positions = rows.mapIndexed { index, task -> calendarRowKey(task, state.workspaceId) to index }.toMap()
    val real = visible.mapNotNull { item -> positions[item.key]?.let { Triple(it, rows[it].id, item.offset) } }
    val first = real.firstOrNull()
    val bookmark = first?.second ?: rows.firstOrNull()?.id ?: return null
    val direction =
        if (first != null && calendarWindowReady(state, content)) {
            calendarEdgeDirection(first.first, real.last().first, rows.size, content.hasEarlier, content.hasMore)
        } else {
            0
        }
    val key = "${state.readerGeneration}:${rows.firstOrNull()?.id}:${rows.lastOrNull()?.id}:$direction"
    return CalendarViewportReading(bookmark, first?.third ?: 0, direction, key)
}

internal fun calendarEdgeDirection(
    first: Int,
    last: Int,
    size: Int,
    earlier: Boolean,
    more: Boolean,
): Int =
    when {
        earlier && first < 8 -> -1
        more && last >= size - 8 -> 1
        else -> 0
    }
