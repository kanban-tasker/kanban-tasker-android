package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnPageQuery
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnSelectionQuery
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultColumnCatalogRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : ColumnCatalogRepository {
        private val reader = ColumnCatalogReader(api)
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun window(
            workspaceId: Int,
            boardId: Int,
            query: ConfiguredColumnPageQuery,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { reader.window(workspaceId, boardId, query) }

        override suspend fun selection(
            workspaceId: Int,
            boardId: Int,
            query: ConfiguredColumnSelectionQuery,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { reader.selection(workspaceId, boardId, query) }

        override suspend fun page(
            workspaceId: Int,
            boardId: Int,
            query: String,
            cursor: String?,
            expectedOwner: CollectionOwner?,
        ) = support.call(expectedOwner = expectedOwner) { reader.page(workspaceId, boardId, query, cursor) }

        override suspend fun detail(
            workspaceId: Int,
            boardId: Int,
            columnId: Int,
            expectedOwner: CollectionOwner?,
        ) = support.call(expectedOwner = expectedOwner) { reader.detail(workspaceId, boardId, columnId) }

        override suspend fun named(
            workspaceId: Int,
            boardId: Int,
            name: String,
            expectedOwner: CollectionOwner?,
        ) = support.call(expectedOwner = expectedOwner) { reader.named(workspaceId, boardId, name) }
    }
