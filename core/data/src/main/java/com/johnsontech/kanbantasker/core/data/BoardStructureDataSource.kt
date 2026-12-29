package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardStructureRepository
import com.johnsontech.kanbantasker.core.model.Board
import retrofit2.HttpException

internal class BoardStructureDataSource(
    private val context: BoardDataContext,
) : BoardStructureRepository {
    override suspend fun createBoard(
        workspaceId: Int,
        name: String,
        description: String?,
    ): Outcome<Board> =
        context.support.call {
            val draft = Board(id = 0, workspaceId = workspaceId, name = name, notes = description)
            context.api.createBoard(workspaceId, draft)
        }

    override suspend fun updateBoard(
        workspaceId: Int,
        board: Board,
    ): Outcome<Board> = context.support.call { context.api.updateBoard(workspaceId, board.id, board) }

    override suspend fun archiveBoard(
        workspaceId: Int,
        boardId: Int,
    ): Outcome<Unit> =
        context.support.call {
            val response = context.api.deleteBoard(workspaceId, boardId)
            if (!response.isSuccessful) throw HttpException(response)
        }
}
