package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.MoveTaskRequest
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serializes user intents against committed revisions, never by refreshing after every drop. */
internal class BoardMoveSession(
    private val columns: BoardColumnPageRepository,
    private val moves: BoardTaskMoveRepository,
) {
    private val writer = Mutex()
    private var epoch = 0L
    private var selection: Selection? = null
    val ready: Boolean get() = selection != null
    val collectionVersion: String? get() = selection?.version

    fun invalidate() {
        epoch++
        selection = null
    }

    suspend fun prepare(
        workspaceId: Int,
        boardId: Int,
    ): Outcome<Unit> {
        invalidate()
        val capturedEpoch = epoch
        val owner = moves.collectionOwner.first() ?: return Outcome.Failure(AppError.Authentication("Sign in to load this board."))
        val result = columns.page(workspaceId, boardId, BoardColumnPageQuery(), owner)
        if (capturedEpoch != epoch || moves.collectionOwner.first() != owner) return denied()
        if (result is Outcome.Failure) return result
        check(result is Outcome.Success)
        return bind(Selection(capturedEpoch, workspaceId, boardId, owner, result.value.page.collectionVersion))
    }

    private fun bind(prepared: Selection): Outcome<Unit> {
        if (revision(prepared.version) == null) return invalidReceipt()
        selection = prepared
        return Outcome.Success(Unit)
    }

    suspend fun prepareFromRead(
        workspaceId: Int,
        boardId: Int,
        owner: CollectionOwner,
        version: String,
    ): Outcome<Unit> {
        invalidate()
        val capturedEpoch = epoch
        if (moves.collectionOwner.first() != owner || capturedEpoch != epoch) return denied()
        return bind(Selection(capturedEpoch, workspaceId, boardId, owner, version))
    }

    suspend fun move(
        taskId: Int,
        columnId: Int,
        request: MoveTaskRequest,
        isArchived: Boolean = false,
    ): Outcome<MoveTaskResult> =
        when (val confirmed = moveConfirmed(taskId, columnId, request, isArchived)) {
            is Outcome.Success -> Outcome.Success(confirmed.value.receipt)
            is Outcome.Failure -> confirmed
        }

    suspend fun moveConfirmed(
        taskId: Int,
        columnId: Int,
        request: MoveTaskRequest,
        isArchived: Boolean = false,
    ): Outcome<BoardCommittedMove> {
        val captured = selection ?: return denied()
        return writer.withLock {
            val current = selection?.takeIf { it.epoch == captured.epoch } ?: return@withLock denied()
            val intent = current.intent(taskId, columnId, request, isArchived)
            val result = moves.move(current.workspaceId, intent, current.owner)
            if (epoch != captured.epoch || moves.collectionOwner.first() != current.owner) return@withLock denied()
            when (val accepted = accept(current, intent, result)) {
                is Outcome.Success -> Outcome.Success(BoardCommittedMove(intent, accepted.value))
                is Outcome.Failure -> accepted
            }
        }
    }

    private fun accept(
        current: Selection,
        intent: BoardTaskMove,
        result: Outcome<MoveTaskResult>,
    ): Outcome<MoveTaskResult> {
        if (result is Outcome.Failure) {
            invalidate()
            return result
        }
        check(result is Outcome.Success)
        val receipt = result.value
        val next = revision(receipt.collectionVersion)
        val matches =
            receipt.clientMoveId == intent.clientMoveId &&
                receipt.task.id == intent.taskId &&
                receipt.task.boardId == intent.boardId &&
                receipt.task.category == intent.category &&
                receipt.task.isArchived == intent.isArchived
        if (!matches || next == null || next <= requireNotNull(revision(current.version))) {
            invalidate()
            return invalidReceipt()
        }
        selection = current.copy(version = requireNotNull(receipt.collectionVersion))
        return result
    }

    private fun revision(value: String?): Long? = value?.takeIf { it.isNotEmpty() && it.all { digit -> digit in '0'..'9' } }?.toLongOrNull()

    private fun denied() = Outcome.Failure(AppError.Conflict("Refresh this board before making another move."))

    private fun invalidReceipt() =
        Outcome.Failure(AppError.Unexpected("The move could not be confirmed. Refresh this board to check its position."))

    private data class Selection(
        val epoch: Long,
        val workspaceId: Int,
        val boardId: Int,
        val owner: CollectionOwner,
        val version: String,
    ) {
        fun intent(
            taskId: Int,
            columnId: Int,
            request: MoveTaskRequest,
            isArchived: Boolean,
        ) = BoardTaskMove(
            boardId = boardId,
            taskId = taskId,
            effectiveColumnId = columnId,
            category = request.category,
            collectionVersion = version,
            clientMoveId = request.clientMoveId,
            beforeTaskId = request.beforeTaskId,
            afterTaskId = request.afterTaskId,
            isArchived = isArchived,
        )
    }
}
