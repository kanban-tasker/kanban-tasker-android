package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultBoardTaskPageRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        private val api: KanbanApiService,
        private val support: RepositorySupport,
    ) : BoardTaskPageRepository {
        private val readerSelection = Mutex()
        private var ownedReader: Pair<CollectionOwner, BoardTaskSummaryReader>? = null
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun page(
            workspaceId: Int,
            query: BoardTaskPageQuery,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { operation ->
            readerFor(expectedOwner, operation::ensureCurrent).page(workspaceId, query, operation::ensureCurrent)
        }

        private suspend fun readerFor(
            owner: CollectionOwner,
            ensureCurrent: () -> Unit,
        ): BoardTaskSummaryReader =
            readerSelection.withLock {
                ensureCurrent()
                ownedReader?.takeIf { it.first == owner }?.second
                    ?: BoardTaskSummaryReader(api).also { ownedReader = owner to it }
            }
    }
