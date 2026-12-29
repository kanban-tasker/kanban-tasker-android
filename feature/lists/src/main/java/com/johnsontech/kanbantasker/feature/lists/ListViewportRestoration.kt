package com.johnsontech.kanbantasker.feature.lists

internal data class ListViewportRestoration(
    val index: Int,
    val key: String,
    val generation: Long,
) {
    val token: String
        get() = "$generation-$key"
}

/** Restore the owned item or group before falling back to its catalog header. */
internal fun listViewportRestoration(
    page: ListsPagingState,
    rows: List<ListPagedRow>,
): ListViewportRestoration? {
    val item = rows.indexOfFirst { restoredItemGeneration(page, it) != null }
    if (item >= 0) return ListViewportRestoration(item, rows[item].key, requireNotNull(restoredItemGeneration(page, rows[item])))

    val group = rows.indexOfFirst { restoredGroupGeneration(page, it) != null }
    if (group >= 0) return ListViewportRestoration(group, rows[group].key, requireNotNull(restoredGroupGeneration(page, rows[group])))

    val header = rows.indexOfFirst { it is ListPagedRow.Header && it.listId == page.catalog.restoreListId }
    return header.takeIf { it >= 0 }?.let { ListViewportRestoration(it, rows[it].key, page.catalog.restoreGeneration) }
}

private fun restoredItemGeneration(
    page: ListsPagingState,
    row: ListPagedRow,
): Long? {
    if (row !is ListPagedRow.Item) return null
    val window = page.windows[row.listId] ?: return null
    val items = if (row.group == null) window.items else window.groupItems[row.group]

    return items?.takeIf { it.restoredItemId == row.item.id }?.restoreGeneration
}

private fun restoredGroupGeneration(
    page: ListsPagingState,
    row: ListPagedRow,
): Long? {
    if (row !is ListPagedRow.Group) return null

    return page.windows[row.listId]
        ?.tags
        ?.takeIf { it.restoredGroup == row.group.key }
        ?.restoreGeneration
}

/** Item checkpoints remain per group; the first visible tagged row owns the header checkpoint. */
internal fun listViewportMemories(
    session: ListPageSession,
    visible: List<ListPagedRow>,
): List<ListPagedAction> =
    buildList {
        visible.filterIsInstance<ListPagedRow.Item>().distinctBy { it.listId to it.group }.forEach {
            add(ListPagedAction.RememberItem(ListPageTarget(session, it.listId), it.item.id, it.group))
        }
        visible.mapNotNull(::visibleTagGroup).distinctBy { it.first }.forEach { (listId, group) ->
            add(ListPagedAction.RememberGroup(ListPageTarget(session, listId), group))
        }
    }

private fun visibleTagGroup(row: ListPagedRow) =
    when (row) {
        is ListPagedRow.Group -> row.listId to row.group.key
        is ListPagedRow.Item -> row.group?.let { row.listId to it }
        else -> null
    }
