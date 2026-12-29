package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskEditorContent
import com.johnsontech.kanbantasker.core.model.TaskEditorContext
import kotlinx.coroutines.flow.Flow

interface TaskEditorRepository {
    val collectionOwner: Flow<CollectionOwner?>

    suspend fun load(
        workspaceId: Int,
        boardId: Int,
        taskId: Int?,
        expectedOwner: CollectionOwner,
    ): Outcome<TaskEditorContent>

    suspend fun context(
        workspaceId: Int,
        boardId: Int,
        expectedOwner: CollectionOwner,
    ): Outcome<TaskEditorContext>
}
