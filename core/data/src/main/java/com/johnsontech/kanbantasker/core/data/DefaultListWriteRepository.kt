package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemConversion
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import com.johnsontech.kanbantasker.core.network.ConvertListItemRequest
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ToggleItemRequest
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultListWriteRepository
    @Inject
    constructor(
        private val api: KanbanApiService,
        private val support: RepositorySupport,
    ) : ListWriteRepository {
        override suspend fun saveList(
            owner: CollectionOwner,
            workspaceId: Int,
            draft: TaskListDraft,
        ) = support.call(expectedOwner = owner) {
            require(workspaceId > 0 && draft.id >= 0)
            if (draft.id == 0) api.createList(workspaceId, draft) else api.updateList(workspaceId, draft.id, draft)
        }

        override suspend fun archiveList(
            owner: CollectionOwner,
            workspaceId: Int,
            listId: Int,
        ) = support.call(expectedOwner = owner) {
            require(workspaceId > 0 && listId > 0)
            val response = api.deleteList(workspaceId, listId)
            if (!response.isSuccessful) throw HttpException(response)
        }

        override suspend fun saveItem(
            owner: CollectionOwner,
            workspaceId: Int,
            draft: TaskListItemDraft,
        ) = support.call(expectedOwner = owner) {
            require(workspaceId > 0 && draft.listId > 0 && draft.id >= 0)
            if (draft.id == 0) {
                api.createListItem(workspaceId, draft.listId, draft)
            } else {
                api.updateListItem(workspaceId, draft.listId, draft.id, draft)
            }
        }

        override suspend fun setCompleted(
            owner: CollectionOwner,
            workspaceId: Int,
            listId: Int,
            itemId: Int,
            completed: Boolean,
        ) = support.call(expectedOwner = owner) {
            require(workspaceId > 0 && listId > 0 && itemId > 0)
            api.toggleListItem(workspaceId, listId, itemId, ToggleItemRequest(completed))
        }

        override suspend fun archiveItem(
            owner: CollectionOwner,
            workspaceId: Int,
            listId: Int,
            itemId: Int,
        ) = support.call(expectedOwner = owner) {
            require(workspaceId > 0 && listId > 0 && itemId > 0)
            val response = api.deleteListItem(workspaceId, listId, itemId)
            if (!response.isSuccessful) throw HttpException(response)
        }

        override suspend fun convert(
            owner: CollectionOwner,
            conversion: ListItemConversion,
        ) = support.call(expectedOwner = owner) {
            require(conversion.workspaceId > 0 && conversion.listId > 0 && conversion.itemId > 0 && conversion.boardId > 0)
            api.convertListItem(
                conversion.workspaceId,
                conversion.listId,
                conversion.itemId,
                ConvertListItemRequest(conversion.boardId, conversion.columnName, conversion.expectedColumnId, conversion.operationId),
            )
        }
    }
