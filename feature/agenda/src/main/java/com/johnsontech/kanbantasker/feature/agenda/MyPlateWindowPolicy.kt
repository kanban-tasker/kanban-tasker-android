package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError

internal const val MY_PLATE_HEADER_LIMIT = 10
internal const val MY_PLATE_TASK_LIMIT = 300

internal fun MyPlateUiState.retiredAuthority(error: AppError): MyPlateUiState =
    copy(
        agenda = null,
        pagedContent = null,
        boardPage = MyPlateBoardPage(error = error),
        loading = false,
        refreshing = false,
        queryChanging = false,
        error = error,
        authorityGeneration = authorityGeneration + 1,
    )

internal fun MyPlateUiState.acceptedContent(
    content: MyPlatePagedContent,
    previous: MyPlatePagedContent?,
): MyPlateUiState {
    val admitted = content.groups.map { it.key }.toSet()
    val prior = previous?.takeIf { it.sameQuery(content.query) }
    val evicted =
        prior
            ?.groups
            .orEmpty()
            .map { it.key }
            .filterNot { it in admitted }
            .toSet()
    val grouping = MyPlateGrouping.valueOf(content.query.grouping.name)
    return copy(
        pagedContent = content,
        expandedGroups = expandedGroups.filterNot { it.grouping == grouping && it.value in evicted }.toSet(),
    )
}

data class MyPlateWindowPosition<K>(
    val first: K? = null,
    val offset: Int = 0,
    val visible: Set<K> = emptySet(),
    val hasEarlier: Boolean = false,
    val hasMore: Boolean = false,
)

internal fun <T, K> retainMyPlateRows(
    rows: List<T>,
    protected: Set<K>,
    preceding: Boolean,
    limit: Int,
    key: (T) -> K,
): List<T>? {
    val indexes = rows.mapIndexedNotNull { index, row -> index.takeIf { key(row) in protected } }
    if (!rows.map(key).containsAll(protected)) return null
    if (rows.size <= limit) return rows
    val earliest = ((indexes.maxOrNull() ?: 0) - limit + 1).coerceAtLeast(0)
    val latest = minOf(indexes.minOrNull() ?: rows.lastIndex, rows.size - limit)
    if (earliest > latest) return null
    val preferred = if (preceding) 0 else rows.size - limit
    val start = preferred.coerceIn(earliest, latest)
    return rows.subList(start, start + limit).toList()
}

internal fun MyPlatePagedContent.headerCapacity(preceding: Boolean): Int {
    val protected = headerPosition.visible + setOfNotNull(taskPin?.first)
    val edge = if (preceding) groups.asReversed() else groups
    val evictable = edge.takeWhile { it.key !in protected }.size
    return (MY_PLATE_HEADER_LIMIT - groups.size + evictable).coerceIn(0, 5)
}

internal fun <T, K> retainsIncomingMyPlateRows(
    previous: List<T>,
    incoming: List<T>,
    retained: List<T>,
    key: (T) -> K,
): Boolean {
    val oldKeys = previous.map(key).toSet()
    val newKeys = incoming.map(key).filterNot { it in oldKeys }.toSet()
    return newKeys.isEmpty() || retained.any { key(it) in newKeys }
}

internal fun <K> MyPlateWindowPosition<K>.accepted(
    mergedKeys: List<K>,
    retainedKeys: List<K>,
    hasNext: Boolean,
    preceding: Boolean,
): MyPlateWindowPosition<K> {
    val lostHead = mergedKeys.firstOrNull() != retainedKeys.firstOrNull()
    val lostTail = mergedKeys.lastOrNull() != retainedKeys.lastOrNull()
    return copy(
        hasEarlier = if (preceding) hasNext || lostHead else hasEarlier || lostHead,
        hasMore = if (preceding) hasMore || lostTail else hasNext || lostTail,
    )
}

internal fun MyPlatePagedContent.sameQuery(other: com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery): Boolean =
    query.copy(asOf = other.asOf, collectionVersion = null) == other.copy(collectionVersion = null)

internal fun myPlateReadReady(
    state: MyPlateUiState,
    content: MyPlatePagedContent,
    key: String?,
    preceding: Boolean,
): Boolean {
    if (state.myPlateReadBusy() || state.error != null || content.invalidated) return false
    if (!content.sameQuery(state.groupedQuery())) return false
    if (key == null) {
        val position = content.headerPosition
        return content.headerCapacity(preceding) > 0 && position.available(preceding)
    }
    val position = content.taskPositions[key] ?: MyPlateWindowPosition(hasMore = content.tasks[key]?.nextCursor != null)
    return position.available(preceding)
}

private fun <K> MyPlateWindowPosition<K>.available(preceding: Boolean): Boolean = if (preceding) hasEarlier else hasMore

private fun MyPlateUiState.myPlateReadBusy(): Boolean = loading || refreshing || queryChanging

internal fun myPlateNavigationReady(
    state: MyPlateUiState,
    owner: com.johnsontech.kanbantasker.core.model.CollectionOwner?,
    content: MyPlatePagedContent,
    key: String,
    id: Int,
): Boolean =
    owner != null &&
        owner == state.myPlateOwner &&
        !state.queryChanging &&
        !state.refreshing &&
        state.error == null &&
        !content.invalidated &&
        content.sameQuery(state.groupedQuery()) &&
        content.tasks[key]?.items?.any { it.id == id } == true

internal fun MyPlateRefresh.adoptViewport(previous: MyPlatePagedContent?): MyPlatePagedContent? {
    if (previous == null) return content
    val visibleGroups = previous.headerPosition.visible - missingGroups
    if (!content.groups.map { it.key }.containsAll(visibleGroups)) return null
    val positions =
        previous.taskPositions.filterKeys { key -> content.tasks.containsKey(key) }.mapValues { (key, position) ->
            position.copy(
                visible = position.visible - missingTasks[key].orEmpty(),
                first =
                    position.first.takeUnless {
                        it in
                            missingTasks[key].orEmpty()
                    },
            )
        }
    val tasksCovered =
        positions.all { (key, position) ->
            content.tasks
                .getValue(key)
                .items
                .map { it.id }
                .containsAll(position.visible)
        }
    val pin = previous.taskPin?.takeUnless { it.first in missingGroups || it.second in missingTasks[it.first].orEmpty() }
    val pinCovered = pin == null || content.tasks[pin.first]?.items?.any { it.id == pin.second } == true
    if (!tasksCovered || !pinCovered) return null
    return content.copy(
        headerPosition =
            previous.headerPosition.copy(
                visible = visibleGroups,
                first =
                    previous.headerPosition.first.takeUnless {
                        it in
                            missingGroups
                    },
                hasEarlier = previous.headerPosition.hasEarlier || content.headerPosition.hasEarlier,
                hasMore =
                    content.nextGroupCursor != null,
            ),
        taskPositions =
            positions.mapValues { (key, position) ->
                position.copy(
                    hasEarlier =
                        position.hasEarlier || content.taskPositions[key]?.hasEarlier == true,
                    hasMore = content.tasks.getValue(key).nextCursor != null,
                )
            },
        taskPin = pin,
    )
}
