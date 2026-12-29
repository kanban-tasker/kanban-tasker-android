package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultBoardTaskMoveRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : BoardTaskMoveRepository {
        private val writer = BoardTaskMoveWriter(api)
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun move(
            workspaceId: Int,
            intent: BoardTaskMove,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { operation ->
            writer.move(workspaceId, intent, operation::ensureCurrent)
        }
    }
