package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.network.BoardTaskMoveWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

/** No full-board reload, cache write, retry or fallback accompanies a guarded mutation. */
internal class BoardTaskMoveWriter(
    private val api: KanbanApiService,
) {
    suspend fun move(
        workspaceId: Int,
        intent: BoardTaskMove,
        ensureCurrent: () -> Unit,
    ): MoveTaskResult {
        validateIntent(workspaceId, intent)
        ensureCurrent()
        val response =
            api.moveBoardTask(
                workspaceId,
                intent.taskId,
                BoardTaskMoveWire(
                    intent.effectiveColumnId,
                    intent.category,
                    intent.collectionVersion,
                    intent.clientMoveId,
                    intent.beforeTaskId,
                    intent.afterTaskId,
                ),
            )
        ensureCurrent()
        validateReceipt(intent, response)
        return response
    }

    private fun validateIntent(
        workspaceId: Int,
        intent: BoardTaskMove,
    ) {
        require(workspaceId > 0 && intent.boardId > 0 && intent.taskId > 0 && intent.effectiveColumnId > 0)
        require(intent.category.length <= 200 && intent.clientMoveId.isNotBlank() && intent.clientMoveId.length <= 200)
        require(intent.collectionVersion.all { it in '0'..'9' })
        require(intent.collectionVersion.toLongOrNull()?.let { it >= 0 } == true)
        val neighbors = listOfNotNull(intent.beforeTaskId, intent.afterTaskId)
        require(neighbors.all { it > 0 && it != intent.taskId } && neighbors.distinct().size == neighbors.size)
    }

    private fun validateReceipt(
        intent: BoardTaskMove,
        response: MoveTaskResult,
    ) {
        require(response.clientMoveId == intent.clientMoveId)
        require(response.task.id == intent.taskId && response.task.boardId == intent.boardId)
        require(response.task.category == intent.category && response.task.isArchived == intent.isArchived)
        val version = requireNotNull(response.collectionVersion)
        require(version.all { it in '0'..'9' })
        val revision = requireNotNull(version.toLongOrNull())
        require(revision > intent.collectionVersion.toLong())
        val orders = response.affectedTasks
        require(orders.all { it.id > 0 } && orders.map { it.id }.distinct().size == orders.size)
        val moved = requireNotNull(orders.singleOrNull { it.id == intent.taskId })
        require(moved.category == response.task.category && moved.positionKey == response.task.positionKey)
    }
}
