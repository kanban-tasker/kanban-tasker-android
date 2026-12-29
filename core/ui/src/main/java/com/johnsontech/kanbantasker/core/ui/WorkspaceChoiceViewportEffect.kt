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
fun WorkspaceChoiceViewportEffect(
    list: LazyListState,
    state: WorkspaceChoiceState,
    actions: WorkspaceChoiceActions,
    enabled: Boolean,
    headerCount: Int = 0,
) {
    val latestState by rememberUpdatedState(state)
    val latestActions by rememberUpdatedState(actions)
    val latestEnabled by rememberUpdatedState(enabled)
    var observed by remember(state.readerGeneration) { mutableStateOf<WorkspaceChoiceViewport?>(null) }
    val admission = remember(state.readerGeneration) { BoardChoiceScrollAdmission() }
    LaunchedEffect(list, state.readerGeneration) {
        snapshotFlow { Triple(list.layoutInfo.visibleItemsInfo, latestEnabled, latestState.workspaceCanRead()) }
            .distinctUntilChanged()
            .collect { (visible, _, _) ->
                val current = latestState
                if (current.readerGeneration != state.readerGeneration) return@collect
                val observation = workspaceChoiceScrollObservation(current, visible) ?: return@collect
                observed = observation.viewport
                latestActions.observe(requireNotNull(observed))
                if (!admission.admitRead(observation.edge, latestEnabled, current.workspaceCanRead())) return@collect
                if (observation.earlier) latestActions.loadEarlier() else latestActions.loadMore()
            }
    }
    WorkspaceChoiceViewportRestore(list, state, observed, headerCount)
}

@Composable
private fun WorkspaceChoiceViewportRestore(
    list: LazyListState,
    state: WorkspaceChoiceState,
    observed: WorkspaceChoiceViewport?,
    headerCount: Int,
) {
    val latestState by rememberUpdatedState(state)
    val latestObserved by rememberUpdatedState(observed)
    LaunchedEffect(state.readerGeneration, state.publication) {
        val restore = state.viewport ?: return@LaunchedEffect
        val current = latestState
        if (current.readerGeneration != state.readerGeneration || current.publication != state.publication || current.viewport != restore) {
            return@LaunchedEffect
        }
        val visible = workspaceChoiceScrollObservation(current, list.layoutInfo.visibleItemsInfo)?.viewport
        val index = workspaceChoiceRestoreAdmission(state, latestObserved, visible, list.isScrollInProgress)
        if (index != null) list.scrollToItem(index + headerCount, restore.scrollOffset)
    }
}

internal fun workspaceChoiceRestoreAdmission(
    state: WorkspaceChoiceState,
    observed: WorkspaceChoiceViewport?,
    visible: WorkspaceChoiceViewport?,
    scrolling: Boolean,
): Int? {
    val restore = state.viewport ?: return null
    if (scrolling || visible == null) return null
    if (!workspaceChoicePixelMatches(restore, observed) ||
        !workspaceChoicePixelMatches(restore, visible) ||
        !workspaceChoiceWindowMatches(restore, state)
    ) {
        return null
    }
    return state.items.indexOfFirst { it.id == restore.workspaceId }.takeIf { it >= 0 }
}

private fun workspaceChoiceWindowMatches(
    expected: WorkspaceChoiceViewport,
    state: WorkspaceChoiceState,
): Boolean = expected.readerGeneration == state.readerGeneration && expected.publication == state.publication

private fun workspaceChoicePixelMatches(
    expected: WorkspaceChoiceViewport,
    sampled: WorkspaceChoiceViewport?,
): Boolean {
    if (sampled == null) return true
    return sampled.readerGeneration == expected.readerGeneration &&
        sampled.workspaceId == expected.workspaceId &&
        sampled.scrollOffset == expected.scrollOffset
}

internal data class WorkspaceChoiceScrollObservation(
    val viewport: WorkspaceChoiceViewport,
    val edge: String?,
    val earlier: Boolean,
)

internal fun workspaceChoiceScrollObservation(
    state: WorkspaceChoiceState,
    visible: List<LazyListItemInfo>,
): WorkspaceChoiceScrollObservation? {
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
    val viewport = WorkspaceChoiceViewport(first.key as Int, -first.offset, state.readerGeneration, state.publication)
    return WorkspaceChoiceScrollObservation(viewport, edge, earlier)
}

internal fun WorkspaceChoiceState.workspaceCanRead() = !loading && !refreshRequired && error == null && collectionVersion != null
