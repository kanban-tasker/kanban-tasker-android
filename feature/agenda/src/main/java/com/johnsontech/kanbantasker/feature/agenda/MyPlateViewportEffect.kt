@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow

data class MyPlateViewport(
    val generation: Long,
    val groups: MyPlateWindowPosition<String>,
    val tasks: Map<String, MyPlateWindowPosition<Int>>,
)

data class MyPlateContinuation(
    val generation: Long,
    val groupKey: String?,
    val preceding: Boolean,
    val first: String?,
    val last: String?,
) {
    internal fun matches(state: MyPlateUiState): Boolean {
        if (generation != state.readerGeneration) return false
        val content = state.pagedContent ?: return false
        val keys =
            if (groupKey == null) {
                content.groups.map { it.key }
            } else {
                content.tasks[groupKey]
                    ?.items
                    .orEmpty()
                    .map { it.id.toString() }
            }
        return keys.firstOrNull() == first && keys.lastOrNull() == last
    }
}

internal data class MyPlateVisibleRow(
    val key: Any,
    val offset: Int,
)

@Composable
internal fun MyPlateViewportEffect(
    list: LazyListState,
    state: MyPlateUiState,
    actions: MyPlateActions,
) {
    val latest = rememberUpdatedState(state)
    val callbacks = rememberUpdatedState(actions)
    LaunchedEffect(list) {
        var claimed: MyPlateContinuation? = null
        snapshotFlow {
            val layout = list.layoutInfo
            latest.value to
                layout.visibleItemsInfo.filter { it.offset + it.size > layout.viewportStartOffset && it.offset < layout.viewportEndOffset }
        }.collect { (current, rows) ->
            val viewport = myPlateViewport(current, rows.map { MyPlateVisibleRow(it.key, it.offset) }) ?: return@collect
            callbacks.value.rememberViewport(viewport)
            val edge = myPlateViewportEdge(current, viewport)
            if (edge != null && edge != claimed) {
                claimed = edge
                callbacks.value.continueWindow(edge)
            }
            if (edge == null) claimed = null
        }
    }
}

internal fun myPlateViewport(
    state: MyPlateUiState,
    rows: List<MyPlateVisibleRow>,
): MyPlateViewport? {
    val content = state.pagedContent ?: return null
    val rendered = state.presentation.groups
    val lookup =
        rendered
            .flatMap { group ->
                listOf("group-header-${group.identity.stableKey}" to (group.identity.value to null)) +
                    group.tasks.map { "${group.identity.stableKey}:${it.identity.stableKey}" to (group.identity.value to it.task.id) }
            }.toMap()
    val real = rows.mapNotNull { row -> lookup[row.key]?.let { Triple(it.first, it.second, row.offset) } }
    val positions =
        real.filter { it.second != null }.groupBy { it.first }.mapValues { (_, visible) ->
            MyPlateWindowPosition(
                first = visible.first().second,
                offset = visible.first().third,
                visible = visible.mapNotNull { it.second }.toSet(),
            )
        }
    return MyPlateViewport(
        state.readerGeneration,
        content.headerPosition.copy(
            first = real.firstOrNull()?.first,
            offset =
                real.firstOrNull()?.third ?: 0,
            visible = real.map { it.first }.toSet(),
        ),
        positions,
    )
}

internal fun MyPlatePagedContent.withViewport(viewport: MyPlateViewport): MyPlatePagedContent {
    val positions =
        tasks.mapValues { (key, page) ->
            val previous = taskPositions[key] ?: MyPlateWindowPosition(hasMore = page.nextCursor != null)
            val observed = viewport.tasks[key]
            if (observed == null) {
                previous.copy(visible = emptySet())
            } else {
                previous.copy(first = observed.first, offset = observed.offset, visible = observed.visible)
            }
        }
    return copy(
        headerPosition =
            headerPosition.copy(
                first = viewport.groups.first,
                offset = viewport.groups.offset,
                visible = viewport.groups.visible,
            ),
        taskPositions = positions,
    )
}

internal fun myPlateViewportEdge(
    state: MyPlateUiState,
    viewport: MyPlateViewport,
): MyPlateContinuation? =
    viewport.tasks.entries.firstNotNullOfOrNull { (key, position) -> myPlateTaskEdge(state, key, position) }
        ?: myPlateHeaderEdge(state, viewport)

private fun myPlateTaskEdge(
    state: MyPlateUiState,
    key: String,
    position: MyPlateWindowPosition<Int>,
): MyPlateContinuation? {
    if (MyPlateGroupIdentity(state.grouping, key) !in state.expandedGroups) return null
    val content = state.pagedContent ?: return null
    val page = content.tasks[key] ?: return null
    val indices = page.items.mapIndexedNotNull { index, row -> index.takeIf { row.id in position.visible } }
    val retained = content.taskPositions[key] ?: MyPlateWindowPosition(hasMore = page.nextCursor != null)
    val direction =
        calendarEdgeDirection(indices.firstOrNull() ?: 0, indices.lastOrNull() ?: 0, page.items.size, retained.hasEarlier, retained.hasMore)
    return state.continuation(key, direction < 0).takeIf { direction != 0 && myPlateReadReady(state, content, key, direction < 0) }
}

private fun myPlateHeaderEdge(
    state: MyPlateUiState,
    viewport: MyPlateViewport,
): MyPlateContinuation? {
    val content = state.pagedContent ?: return null
    val indices = content.groups.mapIndexedNotNull { index, group -> index.takeIf { group.key in viewport.groups.visible } }
    val preceding = (indices.firstOrNull() ?: MY_PLATE_HEADER_LIMIT) < 2
    if (preceding && myPlateReadReady(state, content, null, true)) return state.continuation(null, true)
    if ((indices.lastOrNull() ?: -1) >= content.groups.size - 2 &&
        myPlateReadReady(state, content, null, false)
    ) {
        return state.continuation(null, false)
    }
    return null
}

internal fun MyPlateUiState.continuation(
    key: String?,
    preceding: Boolean,
): MyPlateContinuation {
    val content = requireNotNull(pagedContent)
    val ids =
        if (key == null) {
            content.groups.map { it.key }
        } else {
            content.tasks[key]
                ?.items
                .orEmpty()
                .map { it.id.toString() }
        }
    return MyPlateContinuation(readerGeneration, key, preceding, ids.firstOrNull(), ids.lastOrNull())
}

@Composable
internal fun MyPlateBoardViewportEffect(
    list: LazyListState,
    page: MyPlateBoardPage,
    actions: MyPlateFilterActions,
) {
    val latest = rememberUpdatedState(page)
    val callbacks = rememberUpdatedState(actions)
    LaunchedEffect(list) {
        var claimed: String? = null
        snapshotFlow {
            val layout = list.layoutInfo
            latest.value to
                layout.visibleItemsInfo.filter { it.offset + it.size > layout.viewportStartOffset && it.offset < layout.viewportEndOffset }
        }.collect { (current, visible) ->
            val positions =
                current.items
                    .mapIndexed { index, board ->
                        "${board.identity.workspaceId}:${board.identity.boardId}" to
                            (index to board.identity.boardId)
                    }.toMap()
            val rows = visible.mapNotNull { item -> positions[item.key]?.let { Triple(it.first, it.second, item.offset) } }
            callbacks.value.rememberBoards(rows.map { it.second }, rows.firstOrNull()?.third ?: 0, current.readerGeneration)
            val direction = myPlateBoardEdge(current, rows)
            val claim = "${current.readerGeneration}:${current.items.firstOrNull()?.identity}:$direction"
            if (direction != 0 && claim != claimed) {
                claimed = claim
                callbacks.value.continueBoards(
                    current.readerGeneration,
                    direction < 0,
                    current.items
                        .firstOrNull()
                        ?.identity
                        ?.boardId,
                    current.items
                        .lastOrNull()
                        ?.identity
                        ?.boardId,
                )
            }
            if (direction == 0) claimed = null
        }
    }
}

private fun myPlateBoardEdge(
    page: MyPlateBoardPage,
    rows: List<Triple<Int, Int, Int>>,
): Int {
    if (rows.isEmpty()) return 0
    if (page.loading || page.error != null || page.invalidated) return 0
    return calendarEdgeDirection(rows.first().first, rows.last().first, page.items.size, page.position.hasEarlier, page.position.hasMore)
}
