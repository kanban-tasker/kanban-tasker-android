package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.TaskEditorRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultTaskEditorRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        private val api: KanbanApiService,
        private val support: RepositorySupport,
    ) : TaskEditorRepository {
        private val reader = TaskEditorReader(api)
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun load(
            workspaceId: Int,
            boardId: Int,
            taskId: Int?,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { operation ->
            reader.load(workspaceId, boardId, taskId, operation::ensureCurrent)
        }

        override suspend fun context(
            workspaceId: Int,
            boardId: Int,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { operation ->
            reader.context(workspaceId, boardId, operation::ensureCurrent)
        }
    }
