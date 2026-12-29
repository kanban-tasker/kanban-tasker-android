@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
internal fun rememberMyPlateListState(state: MyPlateUiState): LazyListState =
    remember(state.myPlateOwner) {
        val position = initialMyPlateListPosition(state)
        LazyListState(position.index, position.offset)
    }

internal data class MyPlateListPosition(
    val index: Int = 0,
    val offset: Int = 0,
)

/** Initialise before viewport observation can replace the retained bookmark with the top row. */
internal fun initialMyPlateListPosition(state: MyPlateUiState): MyPlateListPosition {
    val content = state.pagedContent ?: return MyPlateListPosition()
    if (state.myPlateOwner == null || state.queryChanging || !content.sameQuery(state.groupedQuery())) {
        return MyPlateListPosition()
    }
    val groups = state.presentation.groups
    val groupIndex = groups.indexOfFirst { it.identity.value == content.headerPosition.first }
    if (groupIndex < 0) return MyPlateListPosition()
    val group = groups[groupIndex]
    val headerIndex = myPlateLeadingRowCount(state) + groups.take(groupIndex).sumOf(::myPlateGroupRowCount)
    return myPlateBookmarkedGroupPosition(group, content, headerIndex)
}

private fun myPlateBookmarkedGroupPosition(
    group: MyPlateTaskGroup,
    content: MyPlatePagedContent,
    headerIndex: Int,
): MyPlateListPosition {
    val taskPosition = content.taskPositions[group.identity.value]
    if (taskPosition?.first == null || taskPosition.offset != content.headerPosition.offset) {
        return MyPlateListPosition(headerIndex, -content.headerPosition.offset)
    }
    val taskIndex = group.tasks.indexOfFirst { it.task.id == taskPosition.first }
    if (taskIndex < 0) return MyPlateListPosition()
    val previousRowCount = if (group.expanded && group.hasEarlier) 1 else 0
    return MyPlateListPosition(headerIndex + 1 + previousRowCount + taskIndex, -taskPosition.offset)
}

private fun myPlateLeadingRowCount(state: MyPlateUiState): Int {
    val activeFilterRows = if (state.filters.activeCount > 0) 1 else 0
    val previousGroupRows = if (state.pagedContent?.headerPosition?.hasEarlier == true) 2 else 0
    return 5 + activeFilterRows + previousGroupRows
}

private fun myPlateGroupRowCount(group: MyPlateTaskGroup): Int {
    val previousRows = if (group.expanded && group.hasEarlier) 1 else 0
    val toggleRows = if (group.totalCount > MY_PLATE_GROUP_PREVIEW_LIMIT || group.expanded) 1 else 0
    val continuationRows = if (group.paged && group.expanded && group.hasMore) 1 else 0
    return 1 + previousRows + group.tasks.size + toggleRows + continuationRows
}
