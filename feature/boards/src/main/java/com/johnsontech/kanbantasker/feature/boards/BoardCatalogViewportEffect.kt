@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

@Composable
internal fun BoardListViewportEffect(
    state: BoardCatalogState?,
    list: LazyListState,
    capture: (BoardCatalogViewport) -> Unit,
) {
    BoardViewportEffect(
        state,
        { list.layoutInfo.visibleItemsInfo.mapNotNull { row -> (row.key as? Int)?.let { it to -row.offset } } },
        { index, offset -> list.scrollToItem(index, offset) },
        capture,
    )
}

@Composable
internal fun BoardGridViewportEffect(
    state: BoardCatalogState?,
    grid: LazyGridState,
    capture: (BoardCatalogViewport) -> Unit,
) {
    BoardViewportEffect(
        state,
        { grid.layoutInfo.visibleItemsInfo.mapNotNull { row -> (row.key as? Int)?.let { it to -row.offset.y } } },
        { index, offset -> grid.scrollToItem(index, offset) },
        capture,
    )
}

@Composable
private fun BoardViewportEffect(
    state: BoardCatalogState?,
    visible: () -> List<Pair<Int, Int>>,
    scroll: suspend (Int, Int) -> Unit,
    capture: (BoardCatalogViewport) -> Unit,
) {
    if (state == null) return
    val current by rememberUpdatedState(state)
    val currentVisible by rememberUpdatedState(visible)
    val currentCapture by rememberUpdatedState(capture)
    var restored by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(state.restoreGeneration) {
        if (state.restoreGeneration == 0L) return@LaunchedEffect
        val anchor = state.restoreViewport
        val index = state.items.indexOfFirst { it.id == anchor?.boardId }
        if (anchor != null && index >= 0) scroll(index, anchor.scrollOffset) else scroll(0, 0)
        restored = state.restoreGeneration
    }
    LaunchedEffect(Unit) {
        snapshotFlow {
            if (current.loading || restored != current.restoreGeneration) {
                null
            } else {
                currentVisible().firstOrNull { row -> current.items.any { it.id == row.first } }
            }
        }.collect { row -> row?.let { currentCapture(BoardCatalogViewport(it.first, it.second)) } }
    }
}
