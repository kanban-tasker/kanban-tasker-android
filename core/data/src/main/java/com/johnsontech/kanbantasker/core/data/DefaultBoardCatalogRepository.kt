package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultBoardCatalogRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : BoardCatalogRepository {
        private val reader = BoardCatalogReader(api)
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun page(
            workspaceId: Int,
            query: String,
            cursor: String?,
            includeArchived: Boolean,
            anchorBoardId: Int?,
            expectedOwner: CollectionOwner?,
            beforeBoardId: Int?,
        ) = support.call(expectedOwner = expectedOwner) {
            reader.seekPage(workspaceId, query, cursor, includeArchived, BoardCatalogSeek(anchorBoardId, beforeBoardId))
        }

        override suspend fun metadata(
            workspaceId: Int,
            boardId: Int,
            expectedOwner: CollectionOwner?,
        ) = support.call(expectedOwner = expectedOwner) { reader.metadata(workspaceId, boardId) }
    }
