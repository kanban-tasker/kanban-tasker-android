@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
internal fun BoardChoiceViewportEffect(
    list: LazyListState,
    state: BoardChoiceState,
    actions: BoardChoiceActions,
    enabled: Boolean,
) {
    val latestState by rememberUpdatedState(state)
    val latestActions by rememberUpdatedState(actions)
    val latestEnabled by rememberUpdatedState(enabled)
    var observed by remember(state.readerGeneration) { mutableStateOf<BoardChoiceViewport?>(null) }
    val admission = remember(state.readerGeneration) { BoardChoiceScrollAdmission() }
    LaunchedEffect(list, state.readerGeneration) {
        snapshotFlow { Triple(list.layoutInfo.visibleItemsInfo, latestEnabled, latestState.canRead()) }
            .distinctUntilChanged()
            .collect { (visible, _, _) ->
                val current = latestState
                if (current.readerGeneration != state.readerGeneration) return@collect
                val observation = boardChoiceScrollObservation(current, visible) ?: return@collect
                observed = observation.viewport
                latestActions.observe(requireNotNull(observed))
                val next = observation.edge
                if (!admission.admitRead(next, latestEnabled, current.canRead())) return@collect
                if (observation.earlier) latestActions.loadEarlier() else latestActions.loadMore()
            }
    }
    BoardChoiceViewportRestore(list, state, observed)
}

@Composable
private fun BoardChoiceViewportRestore(
    list: LazyListState,
    state: BoardChoiceState,
    observed: BoardChoiceViewport?,
) {
    val latestState by rememberUpdatedState(state)
    val latestObserved by rememberUpdatedState(observed)
    LaunchedEffect(state.readerGeneration, state.publication) {
        val restore = state.viewport ?: return@LaunchedEffect
        val current = latestState
        if (!current.matches(state.readerGeneration, state.publication) || current.viewport != restore) return@LaunchedEffect
        val visible = boardChoiceScrollObservation(current, list.layoutInfo.visibleItemsInfo)?.viewport
        val index = boardChoiceRestoreAdmission(state, latestObserved, visible, list.isScrollInProgress)
        if (index != null) list.scrollToItem(index, restore.offset)
    }
}

internal fun boardChoiceRestoreAdmission(
    state: BoardChoiceState,
    observed: BoardChoiceViewport?,
    visible: BoardChoiceViewport?,
    scrolling: Boolean,
): Int? {
    val restore = state.viewport ?: return null
    if (scrolling || visible == null) return null
    if (!boardChoicePixelMatches(restore, observed) || !boardChoicePixelMatches(restore, visible)) return null
    return boardChoiceRestoreIndex(state, restore)
}

private fun boardChoicePixelMatches(
    expected: BoardChoiceViewport,
    sampled: BoardChoiceViewport?,
): Boolean {
    if (sampled == null) return true
    return sampled.readerGeneration == expected.readerGeneration && sampled.id == expected.id && sampled.offset == expected.offset
}

internal data class BoardChoiceScrollObservation(
    val viewport: BoardChoiceViewport,
    val edge: String?,
    val earlier: Boolean,
)

internal fun boardChoiceScrollObservation(
    state: BoardChoiceState,
    visible: List<LazyListItemInfo>,
): BoardChoiceScrollObservation? {
    val ids = state.items.map { it.id }
    val rows = visible.filter { it.key is Int && it.key in ids }
    val first = rows.firstOrNull() ?: return null
    val earlier = state.hasEarlier && ids.indexOf(first.key as Int) < 8
    val later = state.hasMore && ids.indexOf(rows.last().key as Int) >= ids.size - 8
    val direction =
        when {
            earlier -> "earlier"
            later -> "later"
            else -> null
        }
    val edge = direction?.let { "$it:${ids.firstOrNull()}:${ids.lastOrNull()}" }
    val viewport = BoardChoiceViewport(first.key as Int, -first.offset, state.readerGeneration, state.publication)
    return BoardChoiceScrollObservation(viewport, edge, earlier)
}

internal class BoardChoiceScrollAdmission {
    private var claimed: String? = null

    fun admitRead(
        edge: String?,
        enabled: Boolean,
        canRead: Boolean,
    ): Boolean {
        observe(edge)
        return enabled && canRead && edge != null && admit(edge)
    }

    fun observe(edge: String?) {
        if (edge != claimed) claimed = null
    }

    fun admit(edge: String): Boolean {
        if (claimed == edge) return false
        claimed = edge
        return true
    }
}

internal fun boardChoiceRestoreIndex(
    state: BoardChoiceState,
    viewport: BoardChoiceViewport,
): Int? {
    if (!state.owns(viewport)) return null
    val index = state.items.indexOfFirst { it.id == viewport.id }
    return index.takeIf { it >= 0 }?.plus(if (state.hasEarlier) 1 else 0)
}
