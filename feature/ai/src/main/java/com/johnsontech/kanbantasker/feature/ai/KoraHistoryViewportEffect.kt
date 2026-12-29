@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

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
import kotlinx.coroutines.flow.first

internal data class KoraHistoryViewportState(
    val owner: String,
    val ids: List<Long>,
    val publication: Long,
    val loading: Boolean,
    val hasEarlier: Boolean,
    val hasLater: Boolean,
    val leadingItems: Int,
    val restore: KoraHistoryViewport?,
    val generation: Long,
)

internal data class KoraHistoryViewportActions(
    val observe: (KoraHistoryViewport) -> Unit,
    val earlier: () -> Unit,
    val later: () -> Unit,
)

@Composable
internal fun KoraNewestTranscriptScrollEffect(
    list: LazyListState,
    state: KoraUiState,
) {
    val latestState by rememberUpdatedState(state)
    LaunchedEffect(state.current?.id, state.messageScrollToNewest) {
        scrollKoraTranscriptToNewest(list, state) { latestState }
    }
}

internal suspend fun scrollKoraTranscriptToNewest(
    list: LazyListState,
    admitted: KoraUiState,
    current: () -> KoraUiState,
) {
    if (admitted.current == null && admitted.pendingOutgoing == null) return
    val admittedReader = admitted.workspaceId to admitted.messageReaderGeneration
    val initialIndex = list.firstVisibleItemIndex
    val initialOffset = list.firstVisibleItemScrollOffset
    val measured =
        snapshotFlow {
            Triple(list.layoutInfo.totalItemsCount, transcriptItemCount(current()), list.isScrollInProgress)
        }.first { (count, expected, scrolling) -> scrolling || count == expected }
    val latest = current()
    val latestReader = latest.workspaceId to latest.messageReaderGeneration
    if (latestReader != admittedReader) return
    if (measured.third || list.isScrollInProgress) return
    if (list.firstVisibleItemIndex != initialIndex || list.firstVisibleItemScrollOffset != initialOffset) return
    list.scrollToItem(measured.first - 1)
}

private fun transcriptItemCount(state: KoraUiState): Int {
    val conversation = state.current
    val messageCount = conversation?.messages?.size ?: 0
    val optionalItems =
        listOf(
            state.current == null && state.pendingOutgoing == null,
            regionalKoraError(state.error, state.regionalAvailability) != null,
            state.current != null && (state.messageCursor != null || state.messageRefreshRequired),
            state.messageHasNewer,
            state.acknowledgedMessages.isNotEmpty(),
            (state.pendingActionCount ?: 0) > 0,
            state.pendingOutgoing != null,
            state.sending && state.pendingOutgoing != null || state.applyingActions,
        )
    return 1 + messageCount + state.acknowledgedMessages.size + optionalItems.count { it }
}

@Composable
internal fun KoraHistoryViewportEffect(
    list: LazyListState,
    state: KoraHistoryViewportState,
    actions: KoraHistoryViewportActions,
) {
    val latestState by rememberUpdatedState(state)
    val latestActions by rememberUpdatedState(actions)
    var observed by remember(state.owner) { mutableStateOf<KoraHistoryViewport?>(null) }
    var claimed by remember(state.owner) { mutableStateOf<String?>(null) }
    LaunchedEffect(list, state.owner) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo to list.isScrollInProgress }
            .distinctUntilChanged()
            .collect { (visible, scrolling) ->
                val current = latestState
                val ids = current.ids.toSet()
                val rows = visible.filter { it.key is Long && it.key in ids }
                val first = rows.firstOrNull() ?: return@collect
                observed = KoraHistoryViewport(first.key as Long, -first.offset, current.generation)
                latestActions.observe(requireNotNull(observed))
                if (!scrolling || current.loading) return@collect
                val direction = viewportDirection(current, first.key as Long, rows.last().key as Long) ?: return@collect
                val claim = "${current.publication}:$direction:${current.ids.firstOrNull()}:${current.ids.lastOrNull()}"
                if (claimed == claim) return@collect
                claimed = claim
                if (direction == "earlier") latestActions.earlier() else latestActions.later()
            }
    }
    KoraHistoryRestoreEffect(list, state, observed)
}

@Composable
private fun KoraHistoryRestoreEffect(
    list: LazyListState,
    state: KoraHistoryViewportState,
    observed: KoraHistoryViewport?,
) {
    LaunchedEffect(state.owner, state.publication) {
        val restore = state.restore ?: return@LaunchedEffect
        if (observed != null && observed != restore) return@LaunchedEffect
        val index = state.ids.indexOf(restore.id)
        if (index >= 0) list.scrollToItem(state.leadingItems + index, restore.offset)
    }
}

private fun viewportDirection(
    state: KoraHistoryViewportState,
    first: Long,
    last: Long,
): String? =
    when {
        state.hasEarlier && state.ids.indexOf(first) < 8 -> "earlier"
        state.hasLater && state.ids.indexOf(last) >= state.ids.size - 8 -> "later"
        else -> null
    }
