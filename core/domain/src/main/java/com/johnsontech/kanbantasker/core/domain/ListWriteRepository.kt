package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.ListItemConversion
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft

/** Confirmed writes do not depend on refreshing a complete collection cache. */
interface ListWriteRepository {
    suspend fun saveList(
        owner: CollectionOwner,
        workspaceId: Int,
        draft: TaskListDraft,
    ): Outcome<TaskList>

    suspend fun archiveList(
        owner: CollectionOwner,
        workspaceId: Int,
        listId: Int,
    ): Outcome<Unit>

    suspend fun saveItem(
        owner: CollectionOwner,
        workspaceId: Int,
        draft: TaskListItemDraft,
    ): Outcome<TaskListItem>

    suspend fun setCompleted(
        owner: CollectionOwner,
        workspaceId: Int,
        listId: Int,
        itemId: Int,
        completed: Boolean,
    ): Outcome<TaskListItem>

    suspend fun archiveItem(
        owner: CollectionOwner,
        workspaceId: Int,
        listId: Int,
        itemId: Int,
    ): Outcome<Unit>

    suspend fun convert(
        owner: CollectionOwner,
        conversion: ListItemConversion,
    ): Outcome<KanbanTask>
}
