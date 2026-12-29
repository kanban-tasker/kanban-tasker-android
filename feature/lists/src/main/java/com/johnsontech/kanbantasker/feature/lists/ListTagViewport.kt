package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.ListTagGroupPage

/** Memory-only, opaque request checkpoint. Never identify a group by its label or handle bytes. */
internal class ListTagViewport(
    val owner: CollectionOwner,
    val query: ListItemPageQuery,
    val revision: String,
    val requestCursor: String?,
    val ordinal: Int,
    val counts: ListTagViewportCounts,
) {
    var groupKey: ListTagGroupKey? = null

    fun matches(
        owner: CollectionOwner,
        query: ListItemPageQuery,
    ): Boolean = this.owner == owner && this.query == query

    fun restoredKey(result: ListTagGroupPage): ListTagGroupKey? {
        val page = result.page.takeIf { it.collectionVersion == revision } ?: return null

        return if (groupKey != null) page.items.firstOrNull { it.key == groupKey }?.key else page.items.getOrNull(ordinal)?.key
    }
}

internal data class ListTagViewportCounts(
    val groups: Int?,
    val uniqueItems: Int?,
    val memberships: Int?,
)

/** Bounded by the current header window; retained checkpoints contain no group display data. */
internal class ListTagViewportRegistry {
    private val positions = linkedMapOf<ListTagGroupKey, ListTagViewport>()
    private var selected: ListTagGroupKey? = null

    val checkpoint: ListTagViewport?
        get() = positions[selected] ?: positions.values.firstOrNull()

    val selectedKey: ListTagGroupKey?
        get() = checkpoint?.groupKey

    fun remember(key: ListTagGroupKey) {
        if (key in positions) selected = key
    }

    fun record(
        result: ListTagGroupPage,
        page: ListTagViewport,
    ) {
        result.page.items.forEachIndexed { ordinal, group ->
            positions[group.key] =
                ListTagViewport(page.owner, page.query, page.revision, page.requestCursor, ordinal, page.counts).also {
                    it.groupKey =
                        group.key
                }
        }
    }

    fun clear() {
        positions.clear()
        selected = null
    }

    fun retain(keys: Set<ListTagGroupKey>) {
        positions.keys.retainAll(keys)
        if (selected !in keys) selected = null
    }
}
