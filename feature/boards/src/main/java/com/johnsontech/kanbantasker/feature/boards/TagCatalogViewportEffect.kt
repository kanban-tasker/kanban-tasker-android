@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow

@Composable
internal fun TagCatalogViewportEffect(
    window: TagCatalogWindowState,
    list: LazyListState,
    mutating: Boolean,
    onAction: (TagCatalogAction) -> Unit,
) {
    val current by rememberUpdatedState(window)
    val busy by rememberUpdatedState(mutating)
    val actions by rememberUpdatedState(onAction)
    LaunchedEffect(list) {
        var claimed: String? = null
        snapshotFlow {
            val rows = list.layoutInfo.visibleItemsInfo
            Triple(current, rows.firstOrNull()?.key as? Int, rows.lastOrNull()?.key as? Int)
        }.collect { (state, firstId, lastId) ->
            if (firstId == null || lastId == null) return@collect
            actions(TagCatalogAction.Viewport(firstId))
            if (busy || state.loading || state.error != null) return@collect
            val preceding = direction(state, firstId, lastId) ?: return@collect
            val edge = if (preceding) state.items.firstOrNull()?.id else state.items.lastOrNull()?.id
            val key = "${state.generation}:${state.query}:$preceding:$edge"
            if (claimed != key) {
                claimed = key
                actions(TagCatalogAction.Continue(preceding))
            }
        }
    }
}

private fun direction(
    state: TagCatalogWindowState,
    firstId: Int,
    lastId: Int,
): Boolean? {
    val first = state.items.indexOfFirst { it.id == firstId }
    val last = state.items.indexOfFirst { it.id == lastId }
    return when {
        first < 0 || last < 0 -> null
        state.hasEarlier && first < 8 -> true
        state.hasMore && last >= state.items.size - 8 -> false
        else -> null
    }
}
