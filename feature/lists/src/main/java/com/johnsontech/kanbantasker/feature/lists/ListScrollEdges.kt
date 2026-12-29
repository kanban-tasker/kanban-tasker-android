package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.ListTagGroupKey

private const val PREFETCH_ROWS = 4

/** Derive edge requests from visible identities, not offsets that change when batches are trimmed. */
internal fun listScrollEdges(
    page: ListsPagingState,
    rows: List<ListPagedRow>,
    visible: List<ListPagedRow>,
    earlier: Boolean,
): List<ListPagedAction> =
    buildList {
        val session = page.session ?: return@buildList
        val boundary = if (earlier) visible.firstOrNull() else visible.lastOrNull()
        val index = rows.indexOf(boundary)
        if (nearListEdge(index, rows.size, earlier)) {
            add(ListPagedAction.CatalogEdge(session, page.catalog.publication, earlier))
        }

        visible.groupBy { it.listId }.forEach { (listId, visibleRows) ->
            val window = page.windows[listId] ?: return@forEach
            val target = ListPageTarget(session, listId)
            addAll(itemEdges(target, window, visibleRows, earlier))
            val groups = window.tags ?: return@forEach
            val keys = visibleRows.mapNotNull(::rowGroup)
            val key = if (earlier) keys.firstOrNull() else keys.lastOrNull()
            val groupIndex = groups.groups.indexOfFirst { it.key == key }
            if (nearListEdge(groupIndex, groups.groups.size, earlier)) {
                add(ListPagedAction.WindowEdge(target, groups.publication, earlier))
            }
        }
    }

private fun itemEdges(
    target: ListPageTarget,
    window: ListVisibleWindowState,
    visible: List<ListPagedRow>,
    earlier: Boolean,
): List<ListPagedAction> =
    visible.filterIsInstance<ListPagedRow.Item>().groupBy { it.group }.mapNotNull { (group, items) ->
        val state = if (group == null) window.items else window.groupItems[group]
        state ?: return@mapNotNull null
        val item = if (earlier) items.first() else items.last()
        val index = state.items.indexOfFirst { it.id == item.item.id }

        if (nearListEdge(index, state.items.size, earlier)) ListPagedAction.WindowEdge(target, state.publication, earlier, group) else null
    }

private fun rowGroup(row: ListPagedRow): ListTagGroupKey? =
    when (row) {
        is ListPagedRow.Group -> row.group.key
        is ListPagedRow.Item -> row.group
        is ListPagedRow.Status -> row.group
        is ListPagedRow.Header -> null
    }

internal fun nearListEdge(
    index: Int,
    size: Int,
    earlier: Boolean,
): Boolean = index >= 0 && if (earlier) index < PREFETCH_ROWS else index >= size - PREFETCH_ROWS
