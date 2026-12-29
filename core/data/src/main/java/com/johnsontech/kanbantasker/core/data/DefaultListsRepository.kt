package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.CachedDocumentType
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.ListsRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import com.johnsontech.kanbantasker.core.network.ConvertListItemRequest
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ReorderItemsRequest
import com.johnsontech.kanbantasker.core.network.ToggleItemRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Singleton
class DefaultListsRepository
    @Inject
    constructor(
        private val accessRepository: AccessRepository,
        private val sessionRepository: SessionRepository,
        private val cache: DocumentCache,
        private val api: KanbanApiService,
        private val support: RepositorySupport,
    ) : ListsRepository {
        override fun lists(workspaceId: Int): Flow<List<TaskList>> =
            combine(sessionRepository.state, accessRepository.state, ::Pair).flatMapLatest { (session, access) ->
                val user = (session as? SessionState.Authenticated)?.user
                val scope = user?.let { support.scopeFor(it.id, workspaceId) }
                if (access !is AccessState.Granted || scope == null) {
                    flowOf(emptyList())
                } else {
                    cache.observe(scope, CachedDocumentType.LIST, TaskList.serializer())
                }
            }

        override suspend fun refresh(workspaceId: Int): Outcome<List<TaskList>> =
            support.call { operation ->
                refreshInternal(workspaceId, operation)
            }

        override suspend fun saveList(
            workspaceId: Int,
            draft: TaskListDraft,
        ): Outcome<TaskList> =
            support.callMutationThenBestEffortRefresh(
                mutation = {
                    if (draft.id == 0) api.createList(workspaceId, draft) else api.updateList(workspaceId, draft.id, draft)
                },
                refresh = { operation, _ -> refreshInternal(workspaceId, operation) },
            )

        override suspend fun archiveList(
            workspaceId: Int,
            listId: Int,
        ): Outcome<Unit> =
            support.call { operation ->
                api.deleteList(workspaceId, listId)
                refreshInternal(workspaceId, operation)
            }

        override suspend fun saveItem(
            workspaceId: Int,
            draft: TaskListItemDraft,
        ): Outcome<TaskListItem> =
            support.callMutationThenBestEffortRefresh(
                mutation = {
                    if (draft.id == 0) {
                        api.createListItem(workspaceId, draft.listId, draft)
                    } else {
                        api.updateListItem(workspaceId, draft.listId, draft.id, draft)
                    }
                },
                refresh = { operation, _ -> refreshInternal(workspaceId, operation) },
            )

        override suspend fun toggleItem(
            workspaceId: Int,
            listId: Int,
            itemId: Int,
        ): Outcome<TaskListItem> =
            support.call { operation ->
                val existing = api.listItemDetail(workspaceId, listId, itemId)
                operation.ensureCurrent()
                require(existing.id == itemId && existing.listId == listId)
                require(existing.workspaceId == null || existing.workspaceId == workspaceId)
                val updated = api.toggleListItem(workspaceId, listId, itemId, ToggleItemRequest(!existing.isCompleted))
                refreshInternal(workspaceId, operation)
                updated
            }

        override suspend fun reorderItems(
            workspaceId: Int,
            listId: Int,
            orderedIds: List<Int>,
        ): Outcome<List<TaskListItem>> =
            support.call { operation ->
                api.reorderListItems(workspaceId, listId, ReorderItemsRequest(orderedIds))
                refreshInternal(workspaceId, operation).first { it.id == listId }.items
            }

        override suspend fun archiveItem(
            workspaceId: Int,
            listId: Int,
            itemId: Int,
        ): Outcome<Unit> =
            support.call { operation ->
                api.deleteListItem(workspaceId, listId, itemId)
                refreshInternal(workspaceId, operation)
            }

        override suspend fun convertToTask(
            workspaceId: Int,
            listId: Int,
            itemId: Int,
            boardId: Int,
            columnName: String?,
        ): Outcome<KanbanTask> =
            support.call { operation ->
                val task = api.convertListItem(workspaceId, listId, itemId, ConvertListItemRequest(boardId, columnName))
                refreshInternal(workspaceId, operation)
                task
            }

        private suspend fun refreshInternal(
            workspaceId: Int,
            operation: RepositoryOperation,
        ): List<TaskList> {
            val lists =
                api.readListMetadataCatalog(workspaceId, operation::ensureCurrent).map { list ->
                    list.copy(items = api.readListItemCatalog(workspaceId, list.id, operation::ensureCurrent))
                }
            operation.ensureCurrent()
            cache.replace(
                operation.scope(workspaceId),
                CachedDocumentType.LIST,
                lists,
                TaskList.serializer(),
            ) { it.id.toString() }
            return lists
        }
    }
