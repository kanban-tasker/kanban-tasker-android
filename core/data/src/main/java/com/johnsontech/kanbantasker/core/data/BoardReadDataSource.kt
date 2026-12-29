package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardReadRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardSnapshot
import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.coroutines.flow.Flow

internal class BoardReadDataSource(
    private val context: BoardDataContext,
) : BoardReadRepository {
    override fun boards(workspaceId: Int): Flow<List<Board>> = context.boards(workspaceId)

    override fun snapshot(
        workspaceId: Int,
        boardId: Int,
    ): Flow<BoardSnapshot?> = context.snapshot(workspaceId, boardId)

    override suspend fun refresh(workspaceId: Int): Outcome<List<Board>> =
        context.support.call { operation -> context.refreshBoards(workspaceId, operation) }

    override suspend fun refreshBoard(
        workspaceId: Int,
        boardId: Int,
    ): Outcome<BoardSnapshot> = context.support.call { operation -> context.refreshBoard(workspaceId, boardId, operation) }

    override suspend fun task(
        workspaceId: Int,
        taskId: Int,
    ): Outcome<KanbanTask> = context.support.call { context.findTask(workspaceId, taskId) }
}
