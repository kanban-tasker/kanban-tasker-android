package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskRequest

object BoardMoveCalculator {
    fun request(
        movingTaskId: Int,
        targetCategory: String,
        targetTasks: List<KanbanTask>,
        insertionIndex: Int,
        clientMoveId: String,
    ): MoveTaskRequest {
        val movingIndex = targetTasks.indexOfFirst { it.id == movingTaskId }
        val withoutMoving = targetTasks.filterNot { it.id == movingTaskId }
        val adjustedInsertionIndex =
            if (movingIndex >= 0 && movingIndex < insertionIndex) {
                insertionIndex - 1
            } else {
                insertionIndex
            }
        val index = adjustedInsertionIndex.coerceIn(0, withoutMoving.size)
        return MoveTaskRequest(
            category = targetCategory,
            beforeTaskId = withoutMoving.getOrNull(index)?.id,
            afterTaskId = withoutMoving.getOrNull(index - 1)?.id,
            clientMoveId = clientMoveId,
        )
    }

    fun applyOptimistic(
        tasks: List<KanbanTask>,
        taskId: Int,
        request: MoveTaskRequest,
    ): List<KanbanTask> {
        val moving = tasks.firstOrNull { it.id == taskId } ?: return tasks
        val remaining = tasks.filterNot { it.id == taskId }
        val targetIndices = remaining.withIndex().filter { it.value.category == request.category }
        val absoluteIndex =
            when {
                request.beforeTaskId != null -> remaining.indexOfFirst { it.id == request.beforeTaskId }.takeIf { it >= 0 }
                request.afterTaskId != null -> remaining.indexOfFirst { it.id == request.afterTaskId }.takeIf { it >= 0 }?.plus(1)
                targetIndices.isNotEmpty() -> targetIndices.last().index + 1
                else -> remaining.size
            } ?: remaining.size
        return remaining.toMutableList().apply {
            add(absoluteIndex.coerceIn(0, size), moving.copy(category = request.category))
        }
    }
}
