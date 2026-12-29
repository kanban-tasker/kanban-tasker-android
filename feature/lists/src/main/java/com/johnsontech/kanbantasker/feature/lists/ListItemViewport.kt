package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemPage
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery

/** Opaque, memory-only page position. No cursor decoding or item-content retention. */
internal class ListItemViewport(
    val owner: CollectionOwner,
    val query: ListItemPageQuery,
    val revision: String,
    val requestCursor: String?,
    val itemId: Int,
    val totalCount: Int?,
) {
    fun matches(
        owner: CollectionOwner,
        query: ListItemPageQuery,
    ): Boolean =
        this.owner == owner &&
            this.query.copy(anchorItemId = null, beforeItemId = null) ==
            query.copy(anchorItemId = null, beforeItemId = null)

    fun restoredItem(result: ListItemPage): Int? =
        itemId.takeIf { result.page.collectionVersion == revision && result.page.items.any { row -> row.id == itemId } }
}

internal class ListItemViewportRegistry {
    private val positions = mutableMapOf<Int, ListItemViewport>()

    fun checkpoint(itemId: Int?): ListItemViewport? = positions[itemId]

    fun record(
        result: ListItemPage,
        page: ListItemViewport,
    ) {
        result.page.items.forEach {
            positions[it.id] = ListItemViewport(page.owner, page.query, page.revision, page.requestCursor, it.id, page.totalCount)
        }
    }

    fun clear() = positions.clear()

    fun retain(itemIds: Set<Int>) = positions.keys.retainAll(itemIds)
}

internal class ListTagWindowViewport(
    val header: ListTagViewport,
    val items: ListItemViewport?,
)
