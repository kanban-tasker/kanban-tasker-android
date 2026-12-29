package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.ListTagGroupPage
import com.johnsontech.kanbantasker.core.model.ListTagGroupSeek
import com.johnsontech.kanbantasker.core.model.TaskListItem

interface ListTagReadRepository {
    suspend fun groups(
        owner: CollectionOwner,
        query: ListItemPageQuery,
        cursor: String?,
        seek: ListTagGroupSeek = ListTagGroupSeek(),
    ): Outcome<ListTagGroupPage>

    suspend fun items(
        owner: CollectionOwner,
        query: ListItemPageQuery,
        group: ListTagGroupKey,
        cursor: String?,
    ): Outcome<CollectionPage<TaskListItem>>
}
