package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.ListTagGroupSeek
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultListTagReadRepository
    @Inject
    constructor(
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : ListTagReadRepository {
        private val reader = ListTagPageReader(api)

        override suspend fun groups(
            owner: CollectionOwner,
            query: ListItemPageQuery,
            cursor: String?,
            seek: ListTagGroupSeek,
        ) = support.call(expectedOwner = owner) { reader.groups(query, cursor, seek) }

        override suspend fun items(
            owner: CollectionOwner,
            query: ListItemPageQuery,
            group: ListTagGroupKey,
            cursor: String?,
        ) = support.call(expectedOwner = owner) { reader.items(query, group, cursor) }
    }
