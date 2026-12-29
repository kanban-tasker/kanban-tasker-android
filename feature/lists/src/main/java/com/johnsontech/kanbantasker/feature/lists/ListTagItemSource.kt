package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemPage
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey

/** An opaque group selects the item source, but never supplies item or completion totals. */
internal class ListTagItemSource(
    private val reader: ListTagReadRepository,
    private var group: ListTagGroupKey,
) {
    fun renew(key: ListTagGroupKey) {
        require(key == group)
        group = key
    }

    suspend fun read(
        owner: CollectionOwner,
        query: ListItemPageQuery,
        cursor: String?,
    ): Outcome<ListItemPage> =
        when (val result = reader.items(owner, query, group, cursor)) {
            is Outcome.Success ->
                Outcome.Success(
                    ListItemPage(
                        result.value,
                        isAnchoredWindow =
                            query.anchorItemId != null || query.beforeItemId != null,
                    ),
                )
            is Outcome.Failure -> result
        }
}
