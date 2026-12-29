package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.TaskListItem

internal sealed interface ListPagedRow {
    val listId: Int
    val key: String

    data class Header(
        val list: ListCatalogItem,
    ) : ListPagedRow {
        override val listId = list.id
        override val key = "list-$listId"
    }

    data class Item(
        override val listId: Int,
        val item: TaskListItem,
        val ordinal: Int,
        val group: ListTagGroupKey? = null,
    ) : ListPagedRow {
        override val key = "item-$listId-${group ?: "all"}-${item.id}"
    }

    data class Group(
        override val listId: Int,
        val group: ListTagGroup,
        val ordinal: Int,
        val expanded: Boolean,
    ) : ListPagedRow {
        override val key = "group-$listId-${group.key}"
    }

    data class Status(
        override val listId: Int,
        val ordinal: Int,
        val group: ListTagGroupKey? = null,
    ) : ListPagedRow {
        override val key = "status-$listId-${group ?: "all"}"
    }
}

/** Flattening keeps large expanded groups lazy; labels never establish a protected group's identity. */
internal fun pagedListRows(page: ListsPagingState): List<ListPagedRow> =
    buildList {
        page.catalog.items.forEach { list ->
            add(ListPagedRow.Header(list))
            val window = page.windows[list.id]
            if (window?.tags != null) {
                addTagRows(list.id, window)
            } else {
                window?.items?.items?.forEach { add(ListPagedRow.Item(list.id, it, 0)) }
                add(ListPagedRow.Status(list.id, 0))
            }
        }
    }

private fun MutableList<ListPagedRow>.addTagRows(
    listId: Int,
    window: ListVisibleWindowState,
) {
    requireNotNull(window.tags).groups.forEachIndexed { index, group ->
        val ordinal = index + 1
        val expanded = window.groupItems[group.key]
        add(ListPagedRow.Group(listId, group, ordinal, expanded != null))
        expanded?.let { items ->
            items.items.forEach { add(ListPagedRow.Item(listId, it, ordinal, group.key)) }
            add(ListPagedRow.Status(listId, ordinal, group.key))
        }
    }
    add(ListPagedRow.Status(listId, 0))
}
