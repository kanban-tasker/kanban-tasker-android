@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow

@Composable
internal fun TodayViewportEffect(
    list: LazyListState,
    state: TodayUiState,
    actions: TodayActions,
) {
    val latest = rememberUpdatedState(state)
    val callbacks = rememberUpdatedState(actions)
    LaunchedEffect(list) {
        var claimed: String? = null
        snapshotFlow { latest.value to list.layoutInfo.visibleItemsInfo }.collect { (current, visible) ->
            val readings = todayViewportReadings(current, visible)
            readings.forEach { callbacks.value.rememberViewport(it.kind, it.taskId, it.offset) }
            val edge = readings.firstOrNull { it.direction != 0 }
            if (edge != null && edge.claim != claimed) {
                claimed = edge.claim
                if (edge.direction < 0) callbacks.value.loadPrevious(edge.kind) else callbacks.value.loadMore(edge.kind)
            }
        }
    }
}

private data class TodayViewportReading(
    val kind: TodaySectionKind,
    val taskId: Int,
    val offset: Int,
    val direction: Int,
    val claim: String,
)

private fun todayViewportReadings(
    state: TodayUiState,
    visible: List<LazyListItemInfo>,
): List<TodayViewportReading> {
    val content = state.pagedContent ?: return emptyList()
    return state.presentation.sections.filterIsInstance<TodaySection.Tasks>().mapNotNull { section ->
        val resource = section.kind.pageSection() ?: return@mapNotNull null
        val rows = content.page(resource).items
        val positions = rows.mapIndexed { index, row -> row.stableAgendaKey(section.kind) to index }.toMap()
        val real = visible.mapNotNull { item -> positions[item.key]?.let { Triple(it, rows[it].id, item.offset) } }
        val first = real.firstOrNull() ?: return@mapNotNull null
        val direction = todayViewportDirection(state, section, first.first, real.last().first, rows.size)
        val claim = "${state.readerGeneration}:${section.kind}:${rows.firstOrNull()?.id}:${rows.lastOrNull()?.id}:$direction"
        TodayViewportReading(section.kind, first.second, first.third, direction, claim)
    }
}

private fun todayViewportDirection(
    state: TodayUiState,
    section: TodaySection.Tasks,
    first: Int,
    last: Int,
    size: Int,
): Int {
    val ready = section.expanded && !state.loading && !state.refreshing && state.pagedContent?.loading?.isEmpty() == true
    if (!ready || section.invalidated || section.error != null) return 0
    return calendarEdgeDirection(first, last, size, section.hasEarlier, section.hasMore)
}
