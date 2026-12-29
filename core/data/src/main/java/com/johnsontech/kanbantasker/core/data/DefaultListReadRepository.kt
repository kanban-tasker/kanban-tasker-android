package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListCardPageQuery
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultListReadRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : ListReadRepository {
        private val catalog = ListCatalogReader(api)
        private val itemPages = ListItemPageReader(api)
        private val cards = ListCardPageReader(api)
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun cards(
            owner: CollectionOwner,
            query: ListCardPageQuery,
            cursor: String?,
        ) = support.call(expectedOwner = owner) { cards.page(query, cursor) }

        override suspend fun lists(
            owner: CollectionOwner,
            workspaceId: Int,
            query: String,
            cursor: String?,
            anchorListId: Int?,
            includeArchived: Boolean,
        ) = support.call(expectedOwner = owner) { catalog.page(workspaceId, query, cursor, anchorListId, includeArchived) }

        override suspend fun metadata(
            owner: CollectionOwner,
            workspaceId: Int,
            listId: Int,
        ) = support.call(expectedOwner = owner) { catalog.metadata(workspaceId, listId) }

        override suspend fun items(
            owner: CollectionOwner,
            query: ListItemPageQuery,
            cursor: String?,
        ) = support.call(expectedOwner = owner) { itemPages.page(query, cursor) }

        override suspend fun item(
            owner: CollectionOwner,
            workspaceId: Int,
            listId: Int,
            itemId: Int,
        ) = support.call(expectedOwner = owner) { itemPages.detail(workspaceId, listId, itemId) }
    }
