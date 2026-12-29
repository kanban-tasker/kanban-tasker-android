package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.TagCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TagCatalogQuery
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultTagCatalogRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : TagCatalogRepository {
        private val reader = TagCatalogReader(api)
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun page(
            workspaceId: Int,
            query: TagCatalogQuery,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { reader.page(workspaceId, query) }
    }
