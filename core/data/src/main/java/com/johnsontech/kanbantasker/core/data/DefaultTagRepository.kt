package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.CachedDocumentType
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.TagRepository
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.model.TaskTagDraft
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.TaskTagWriteRequest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultTagRepository
    @Inject
    constructor(
        private val api: KanbanApiService,
        private val support: RepositorySupport,
        private val cache: DocumentCache,
    ) : TagRepository {
        override suspend fun tags(workspaceId: Int): Outcome<List<TaskTag>> =
            support.call { operation ->
                readCompleteCollection(operation::ensureCurrent) { cursor -> api.tags(workspaceId, cursor) }
            }

        override suspend fun save(
            workspaceId: Int,
            draft: TaskTagDraft,
        ): Outcome<TaskTag> =
            support.call { operation ->
                val request = TaskTagWriteRequest(draft.name.trim(), draft.colorHex)
                val saved =
                    if (draft.id == 0) {
                        api.createTag(workspaceId, request)
                    } else {
                        api.updateTag(workspaceId, draft.id, request)
                    }
                invalidateTagDependentCaches(workspaceId, operation)
                saved
            }

        override suspend fun delete(
            workspaceId: Int,
            tagId: Int,
            removeFromTasks: Boolean,
        ): Outcome<Unit> =
            support.call { operation ->
                api.deleteTag(workspaceId, tagId, removeFromTasks)
                invalidateTagDependentCaches(workspaceId, operation)
            }

        private suspend fun invalidateTagDependentCaches(
            workspaceId: Int,
            operation: RepositoryOperation,
        ) {
            operation.ensureCurrent()
            val scope = operation.scope(workspaceId)
            TAG_DEPENDENT_CACHE_TYPES.forEach { type -> cache.clear(scope, type) }
        }

        private companion object {
            val TAG_DEPENDENT_CACHE_TYPES =
                listOf(
                    CachedDocumentType.BOARD_SNAPSHOT,
                    CachedDocumentType.LIST,
                    CachedDocumentType.TAG,
                )
        }
    }
