package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.TaskEditorContent
import com.johnsontech.kanbantasker.core.model.TaskEditorContext
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class TaskEditorReader(
    private val api: KanbanApiService,
) {
    private val boards = BoardCatalogReader(api)

    suspend fun load(
        workspaceId: Int,
        boardId: Int,
        taskId: Int?,
        ensureCurrent: () -> Unit,
    ): TaskEditorContent {
        require(workspaceId > 0 && boardId > 0 && (taskId == null || taskId > 0))
        ensureCurrent()
        val task = taskId?.let { api.taskMetadata(workspaceId, it) }
        ensureCurrent()
        require(task == null || (task.id == taskId && task.boardId > 0))
        requireScalarEditorTask(task)
        return TaskEditorContent(context(workspaceId, task?.boardId ?: boardId, ensureCurrent), task)
    }

    suspend fun context(
        workspaceId: Int,
        boardId: Int,
        ensureCurrent: () -> Unit,
    ): TaskEditorContext {
        ensureCurrent()
        val board = boards.metadata(workspaceId, boardId)
        ensureCurrent()
        return TaskEditorContext(board)
    }
}

private fun requireScalarEditorTask(task: com.johnsontech.kanbantasker.core.model.KanbanTask?) {
    require(task?.steps.orEmpty().isEmpty())
    require(task?.activityEntries.orEmpty().isEmpty())
}
