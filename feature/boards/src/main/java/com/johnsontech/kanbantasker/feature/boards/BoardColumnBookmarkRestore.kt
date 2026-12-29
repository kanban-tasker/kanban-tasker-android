@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** Restore once on composition entry, never chase an old bookmark during new scrolling. */
@Composable
internal fun restoredBoardColumnEntry(
    state: BoardUiState,
    route: BoardRouteViewportState,
    columnId: Int,
    actions: BoardReadActions,
): BoardTaskWindowEntry? {
    val entry = state.read.tasks.columns[columnId]
    val target = remember(route, columnId) { route.column(columnId).viewport }
    var settled by remember(route, columnId) { mutableStateOf(false) }
    var requestedToken by remember(route, columnId) { mutableStateOf<Long?>(null) }
    val replaced = requestedToken != null && entry?.token != requestedToken
    val pending = !settled && !replaced && needsBoardBookmarkRead(entry, target)
    val ready = state.canRestoreBookmark(entry)
    LaunchedEffect(entry?.token, pending, ready) {
        if (pending && ready) {
            requestedToken = requireNotNull(entry).token
            actions.restoreViewport(columnId, entry.token, requireNotNull(target))
        } else if (entry != null && !pending) {
            settled = true
        }
    }
    // Do not publish row zero as the layout's new bookmark while its real target
    // is being read. The replacement actor carries the requested initial offset.
    return if (pending) entry?.pendingBookmark(target) else entry
}

internal fun BoardUiState.canRestoreBookmark(entry: BoardTaskWindowEntry?): Boolean =
    pendingTaskIds.isEmpty() && entry?.window?.loaded == true && entry.window.error == null

private fun BoardTaskWindowEntry.pendingBookmark(target: BoardTaskViewport?): BoardTaskWindowEntry =
    copy(
        window = BoardTaskWindowState(loading = window.error == null, error = window.error),
        initialViewport = target,
    )

internal fun needsBoardBookmarkRead(
    entry: BoardTaskWindowEntry?,
    target: BoardTaskViewport?,
): Boolean =
    entry != null &&
        target != null &&
        entry.window.items.none { it.id == target.taskId }
