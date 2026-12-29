@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.lists

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
internal fun ListPagedViewportEffect(
    page: ListsPagingState,
    rows: List<ListPagedRow>,
    scroll: LazyListState,
    dispatch: (ListPagedAction) -> Unit,
) {
    val session = page.session
    val currentPage by rememberUpdatedState(page)
    val currentRows by rememberUpdatedState(rows)
    val positions = remember { ListScrollPositions() }
    val previousPositions = remember(session) { positions.offsets.toMap() }
    val restoredTokens = remember(session) { linkedSetOf<String>() }
    PreserveListScrollAnchor(rows, scroll)
    LaunchedEffect(session) {
        if (session == null) return@LaunchedEffect

        snapshotFlow {
            val info = scroll.layoutInfo.visibleItemsInfo
            val visible = info.mapNotNull { item -> currentRows.firstOrNull { it.key == item.key } }
            ListScrollSnapshot(
                visible,
                info.associate { it.key.toString() to -it.offset },
                currentPage,
            )
        }.distinctUntilChanged()
            .collect { snapshot ->
                val visible = snapshot.visible
                positions.record(snapshot.offsets)
                dispatch(ListPagedAction.Visible(session, visible.map { it.listId }.distinct()))
                listViewportMemories(session, visible).forEach(dispatch)
                listScrollEdges(snapshot.page, currentRows, visible, earlier = true).forEach(dispatch)
                listScrollEdges(snapshot.page, currentRows, visible, earlier = false).forEach(dispatch)
            }
    }
    val restoration = listViewportRestoration(page, rows)
    LaunchedEffect(session, restoration) {
        if (restoration != null && restoredTokens.add(restoration.token)) {
            while (restoredTokens.size > ListPagingLimits.ROWS_PER_WINDOW) restoredTokens.remove(restoredTokens.first())
            val offset = previousPositions[restoration.key] ?: positions.offsets[restoration.key] ?: 0
            scroll.scrollToItem(restoration.index, offset)
        }
    }
}

private class ListScrollPositions {
    val offsets = linkedMapOf<String, Int>()

    fun record(visible: Map<String, Int>) {
        visible.forEach { (key, offset) ->
            offsets.remove(key)
            offsets[key] = offset
        }
        while (offsets.size > ListPagingLimits.ROWS_PER_WINDOW) offsets.remove(offsets.keys.first())
    }
}

private data class ListScrollSnapshot(
    val visible: List<ListPagedRow>,
    val offsets: Map<String, Int>,
    val page: ListsPagingState,
)

@Composable
private fun PreserveListScrollAnchor(
    rows: List<ListPagedRow>,
    scroll: LazyListState,
) {
    val previous = remember { ListRetainedKeys() }
    val keys = remember(rows) { rows.map(ListPagedRow::key) }
    val first =
        scroll.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            val nextIndex = keys.indexOf(item.key)
            item.key in previous.keys && nextIndex >= 0 && nextIndex != item.index
        }
    val index = keys.indexOf(first?.key)
    val shifted = previous.keys != keys && index >= 0

    SideEffect {
        if (shifted && first != null) scroll.requestScrollToItem(index, -first.offset)
        previous.keys = keys
    }
}

private class ListRetainedKeys {
    var keys: List<String> = emptyList()
}
