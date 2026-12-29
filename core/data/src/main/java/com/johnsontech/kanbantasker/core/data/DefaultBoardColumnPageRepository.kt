package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultBoardColumnPageRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        private val api: KanbanApiService,
        private val support: RepositorySupport,
    ) : BoardColumnPageRepository {
        private val readerSelection = Mutex()
        private var ownedReader: Pair<CollectionOwner, BoardColumnSummaryReader>? = null
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun page(
            workspaceId: Int,
            boardId: Int,
            query: BoardColumnPageQuery,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { operation ->
            readerFor(expectedOwner, operation::ensureCurrent).page(workspaceId, boardId, query, operation::ensureCurrent)
        }

        private suspend fun readerFor(
            owner: CollectionOwner,
            ensureCurrent: () -> Unit,
        ): BoardColumnSummaryReader =
            readerSelection.withLock {
                ensureCurrent()
                ownedReader?.takeIf { it.first == owner }?.second ?: BoardColumnSummaryReader(api).also { ownedReader = owner to it }
            }
    }
