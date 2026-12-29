package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardReadRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardSnapshot
import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

internal class FakeKoraTaskRepository : BoardReadRepository {
    val requests = mutableListOf<Pair<Int, Int>>()
    var lookup: suspend (Int, Int) -> Outcome<KanbanTask> = { workspace, task ->
        Outcome.Success(KanbanTask(id = task, boardId = 5, title = "Actual task", category = "Open", workspaceId = workspace))
    }

    override suspend fun task(
        workspaceId: Int,
        taskId: Int,
    ): Outcome<KanbanTask> {
        requests += workspaceId to taskId
        return lookup(workspaceId, taskId)
    }

    override fun boards(workspaceId: Int): Flow<List<Board>> = flowOf(emptyList())

    override fun snapshot(
        workspaceId: Int,
        boardId: Int,
    ): Flow<BoardSnapshot?> = flowOf(null)

    override suspend fun refresh(workspaceId: Int): Outcome<List<Board>> = error("No board enumeration for task links")

    override suspend fun refreshBoard(
        workspaceId: Int,
        boardId: Int,
    ): Outcome<BoardSnapshot> = error("No cached-board lookup")
}
