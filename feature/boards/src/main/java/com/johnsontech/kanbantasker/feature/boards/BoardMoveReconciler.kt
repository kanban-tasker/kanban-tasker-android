package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskResult

internal object BoardMoveReconciler {
    fun success(
        tasks: List<KanbanTask>,
        result: MoveTaskResult,
        protectedTaskIds: Set<Int>,
    ): List<KanbanTask> {
        val orders = result.affectedTasks.associateBy { it.id }
        return tasks
            .map { current ->
                when {
                    current.id in protectedTaskIds -> current
                    current.id == result.task.id -> result.task
                    orders[current.id] != null ->
                        current.copy(
                            category = requireNotNull(orders[current.id]).category,
                            positionKey = requireNotNull(orders[current.id]).positionKey,
                        )
                    else -> current
                }
            }.sortedWith(TASK_ORDER)
    }

    fun rollback(
        tasks: List<KanbanTask>,
        originalTask: KanbanTask,
    ): List<KanbanTask> =
        tasks
            .map { current -> if (current.id == originalTask.id) originalTask else current }
            .sortedWith(TASK_ORDER)

    private val TASK_ORDER = compareBy<KanbanTask>({ it.category }, { it.positionKey }, { it.id })
}
