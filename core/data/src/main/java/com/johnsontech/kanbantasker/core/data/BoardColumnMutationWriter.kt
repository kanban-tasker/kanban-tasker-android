package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.BoardColumnMutation
import com.johnsontech.kanbantasker.core.model.BoardColumnMutationResult
import com.johnsontech.kanbantasker.core.model.BoardColumnPosition
import com.johnsontech.kanbantasker.core.network.BoardColumnMutationRequests
import com.johnsontech.kanbantasker.core.network.BoardColumnMutationWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

/** No GET, full catalog, Room publication, write retry or legacy transport accompanies a mutation. */
internal class BoardColumnMutationWriter(
    private val api: KanbanApiService,
) {
    suspend fun mutate(
        workspaceId: Int,
        intent: BoardColumnMutation,
        ensureCurrent: () -> Unit,
    ): BoardColumnMutationResult {
        validate(workspaceId, intent)
        ensureCurrent()
        val response = send(workspaceId, intent)
        ensureCurrent()
        validateReceipt(intent, response)
        return BoardColumnMutationResult(response.column, response.collectionVersion)
    }

    private suspend fun send(
        workspaceId: Int,
        intent: BoardColumnMutation,
    ): BoardColumnMutationWire =
        when (intent) {
            is BoardColumnMutation.Write ->
                api.writeBoardColumn(
                    workspaceId,
                    intent.boardId,
                    BoardColumnMutationRequests.Write(
                        intent.column.copy(width = intent.column.width ?: DEFAULT_WIDTH),
                        intent.collectionVersion,
                    ),
                )
            is BoardColumnMutation.Position ->
                api.positionBoardColumn(
                    workspaceId,
                    intent.boardId,
                    intent.move.columnId,
                    BoardColumnMutationRequests.Position(
                        intent.collectionVersion,
                        intent.move.beforeColumnId,
                        intent.move.afterColumnId,
                        intent.move.direction,
                    ),
                )
            is BoardColumnMutation.Remove ->
                api.removeBoardColumn(
                    workspaceId,
                    intent.boardId,
                    intent.columnId,
                    BoardColumnMutationRequests.Remove(intent.collectionVersion, intent.deleteTasks),
                )
            is BoardColumnMutation.Order ->
                api.orderBoardColumns(
                    workspaceId,
                    intent.boardId,
                    BoardColumnMutationRequests.Order(intent.collectionVersion, intent.moves.map(::wireMove)),
                )
        }

    private fun validate(
        workspaceId: Int,
        intent: BoardColumnMutation,
    ) {
        require(workspaceId > 0 && intent.boardId > 0)
        require(revision(intent.collectionVersion) != null)
        when (intent) {
            is BoardColumnMutation.Write -> validateColumn(intent)
            is BoardColumnMutation.Position -> validatePosition(intent.move)
            is BoardColumnMutation.Remove -> require(intent.columnId > 0)
            is BoardColumnMutation.Order -> {
                require(intent.moves.size in 1..MAX_MOVES)
                intent.moves.forEach(::validatePosition)
            }
        }
    }

    private fun validateColumn(intent: BoardColumnMutation.Write) {
        val column = intent.column
        val width = column.width
        val color = column.colorHex
        require(column.id >= 0 && column.columnName.trim().isNotEmpty() && column.columnName.length <= MAX_NAME)
        require(column.maxTaskLimit >= 0 && (width == null || width.isFinite()))
        require(color == null || color.length <= MAX_COLOR)
    }

    private fun validatePosition(move: BoardColumnPosition) {
        require(move.columnId > 0)
        val neighbors = listOfNotNull(move.beforeColumnId, move.afterColumnId)
        require(neighbors.all { it > 0 && it != move.columnId } && neighbors.distinct().size == neighbors.size)
        require(move.direction == null || move.direction in setOf(-1, 1))
        require(move.direction == null || neighbors.isEmpty())
        require(move.direction != null || neighbors.isNotEmpty())
    }

    private fun validateReceipt(
        intent: BoardColumnMutation,
        response: BoardColumnMutationWire,
    ) {
        val next = requireNotNull(revision(response.collectionVersion))
        require(next > requireNotNull(revision(intent.collectionVersion)))
        val expectedId =
            when (intent) {
                is BoardColumnMutation.Write -> intent.column.id
                is BoardColumnMutation.Position -> intent.move.columnId
                else -> null
            }
        if (expectedId == null) {
            require(response.column == null)
        } else {
            val column = requireNotNull(response.column)
            require(column.id > 0 && column.boardId == intent.boardId)
            require(expectedId == 0 || column.id == expectedId)
            validateColumn(BoardColumnMutation.Write(column, response.collectionVersion))
        }
    }

    private fun revision(value: String): Long? =
        value.takeIf { it.isNotEmpty() && it.all { digit -> digit in '0'..'9' } }?.toLongOrNull()?.takeIf { it >= 0 }

    private fun wireMove(move: BoardColumnPosition) =
        BoardColumnMutationRequests.Move(move.columnId, move.beforeColumnId, move.afterColumnId, move.direction)

    private companion object {
        const val MAX_MOVES = 100
        const val MAX_NAME = 120
        const val MAX_COLOR = 16
        const val DEFAULT_WIDTH = 260.0
    }
}
