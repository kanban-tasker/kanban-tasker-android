package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.ListItemPositionRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemMove
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultListItemPositionRepository
    @Inject
    constructor(
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : ListItemPositionRepository {
        private val writer = ListItemPositionWriter(api)

        override suspend fun step(
            owner: CollectionOwner,
            move: ListItemMove,
        ) = support.call(expectedOwner = owner) {
            writer.step(move.workspaceId, move.listId, move.itemId, move.direction, move.collectionVersion)
        }
    }
