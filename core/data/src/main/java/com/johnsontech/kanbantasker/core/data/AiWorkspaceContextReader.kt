package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AiWorkspaceContext
import com.johnsontech.kanbantasker.core.model.AiWorkspaceSnapshot
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.network.AiWorkspaceContextWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class AiWorkspaceContextReader(
    private val api: KanbanApiService,
) {
    suspend fun read(
        workspaceId: Int,
        boardId: Int?,
    ): AiWorkspaceContext {
        PagingCapabilitiesReader(api).supports("ai-workspace-context")
        val context = api.aiWorkspaceContext(workspaceId, boardId)
        require(context.workspaceId == workspaceId && context.profile == "android-v1")
        require(boardId == null || context.boards.all { it.id == boardId })
        validateBounds(context)
        val snapshot =
            AiWorkspaceSnapshot(
                boards =
                    context.boards.map { board ->
                        AiWorkspaceSnapshot.ContextBoard(board.id, board.name, board.columns.map { it.columnName })
                    },
                tasks =
                    context.tasks.map { task ->
                        AiWorkspaceSnapshot.ContextTask(
                            task.id,
                            task.boardId,
                            task.title,
                            task.category,
                            Priority.from(task.colorKey),
                            task.dueAt,
                            task.tags,
                            task.activityEntries,
                        )
                    },
                activeTaskCount = context.activeTaskCount,
            )
        return AiWorkspaceContext(workspaceId, context.workspaceName, emptyList(), snapshot)
    }

    private fun validateBounds(context: AiWorkspaceContextWire) {
        require(context.collectionVersion.isNotBlank())
        require(context.boards.size <= 200 && context.boards.sumOf { it.columns.size } <= 2000)
        require(context.tasks.size <= 200 && context.activeTaskCount >= context.tasks.size)
        require(context.tasks.sumOf { it.activityEntries.size } <= 30)
        val boards = context.boards.map { it.id }.toSet()
        require(boards.size == context.boards.size && boards.all { it > 0 })
        require(
            context.tasks
                .map { it.id }
                .toSet()
                .size == context.tasks.size,
        )
        require(context.tasks.all { it.id > 0 && it.boardId in boards })
    }
}
