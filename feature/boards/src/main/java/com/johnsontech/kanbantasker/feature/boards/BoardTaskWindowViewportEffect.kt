@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow

/** Stable task keys preserve position during prepend/eviction; no deferred scroll command overrides input. */
@Composable
internal fun BoardTaskWindowViewportEffect(
    window: BoardTaskWindowState,
    list: LazyListState,
    callbacks: BoardTaskWindowCallbacks,
    rememberPosition: Boolean = true,
) {
    val current by rememberUpdatedState(window)
    val actions by rememberUpdatedState(callbacks)
    val savePosition by rememberUpdatedState(rememberPosition)
    val boundary = remember(list) { BoardTaskWindowBoundary() }
    LaunchedEffect(list) {
        snapshotFlow {
            val rows = list.layoutInfo.visibleItemsInfo
            val first = rows.firstOrNull()
            val last = rows.lastOrNull()
            val firstId = first?.key as? Int
            val lastId = last?.key as? Int
            if (firstId == null || lastId == null) {
                null
            } else {
                Triple(current, BoardTaskViewport(firstId, (-first.offset).coerceAtLeast(0), lastId), savePosition)
            }
        }.collect { sample ->
            if (sample == null) return@collect
            val (state, viewport, saveBookmark) = sample
            if (state.items.none { it.id == viewport.taskId }) return@collect
            // Retention follows the live viewport even while a drag suppresses route bookmarks.
            actions.viewport(viewport)
            if (saveBookmark) actions.bookmark(viewport)
            when (boundary.claim(state, viewport, requireNotNull(viewport.lastTaskId))) {
                BoardTaskWindowBoundary.Direction.PREVIOUS -> actions.previous()
                BoardTaskWindowBoundary.Direction.NEXT -> actions.more()
                null -> Unit
            }
        }
    }
}
