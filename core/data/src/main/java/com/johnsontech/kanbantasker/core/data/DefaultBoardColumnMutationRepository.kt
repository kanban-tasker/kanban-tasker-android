package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.BoardColumnMutationRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnMutation
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultBoardColumnMutationRepository
    @Inject
    constructor(
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : BoardColumnMutationRepository {
        private val writer = BoardColumnMutationWriter(api)

        override suspend fun mutate(
            workspaceId: Int,
            intent: BoardColumnMutation,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { operation ->
            writer.mutate(workspaceId, intent, operation::ensureCurrent)
        }
    }
