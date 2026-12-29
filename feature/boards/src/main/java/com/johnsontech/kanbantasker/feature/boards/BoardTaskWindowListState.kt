@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary

/** A reopened column reads from its actual bookmarked task. Initialise its offset once, before layout. */
@Composable
internal fun rememberBoardTaskWindowListState(
    entry: BoardTaskWindowEntry?,
    route: BoardRouteViewportState? = null,
    columnId: Int = 0,
): LazyListState =
    remember(route, entry?.token) {
        val position = initialBoardTaskListPosition(entry, route?.column(columnId)?.viewport)
        LazyListState(position.index, position.offset)
    }

internal data class BoardTaskListPosition(
    val index: Int = 0,
    val offset: Int = 0,
)

internal fun initialBoardTaskListPosition(
    entry: BoardTaskWindowEntry?,
    saved: BoardTaskViewport?,
): BoardTaskListPosition {
    val rows = entry?.window?.items.orEmpty()
    val target = saved?.takeIf { candidate -> rows.any { it.id == candidate.taskId } } ?: entry?.initialViewport
    val index = rows.indexOfFirst { it.id == target?.taskId }
    return when {
        index >= 0 -> BoardTaskListPosition(index, requireNotNull(target).offset.coerceAtLeast(0))
        rows.isEmpty() && target == entry?.initialViewport -> BoardTaskListPosition(offset = target?.offset?.coerceAtLeast(0) ?: 0)
        else -> BoardTaskListPosition()
    }
}

@Composable
internal fun rememberBoardHeaderListState(
    columns: List<BoardColumnSummary>,
    route: BoardRouteViewportState,
): LazyListState =
    remember(route) {
        val position = initialBoardHeaderListPosition(columns, route.header)
        LazyListState(position.index, position.offset)
    }

internal fun initialBoardHeaderListPosition(
    columns: List<BoardColumnSummary>,
    saved: BoardTaskViewport?,
): BoardTaskListPosition {
    val index = columns.indexOfFirst { it.column.id == saved?.taskId }
    return BoardTaskListPosition(index.coerceAtLeast(0), if (index >= 0) saved?.offset?.coerceAtLeast(0) ?: 0 else 0)
}

internal fun BoardTaskWindowCallbacks.rememberIn(
    route: BoardRouteViewportState,
    columnId: Int,
): BoardTaskWindowCallbacks =
    copy(bookmark = { value ->
        route.rememberTask(columnId, value)
        bookmark(value)
    })
