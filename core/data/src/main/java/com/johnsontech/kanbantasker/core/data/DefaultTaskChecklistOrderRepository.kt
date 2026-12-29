package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskChecklistOrderRepository
import com.johnsontech.kanbantasker.core.network.ReorderTaskStepsRequest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultTaskChecklistOrderRepository
    @Inject
    constructor(
        private val context: BoardDataContext,
    ) : TaskChecklistOrderRepository {
        override suspend fun reorderSteps(
            workspaceId: Int,
            taskId: Int,
            orderedStepIds: List<Int>,
        ): Outcome<Unit> =
            context.support.call { operation ->
                val boardId = context.findTask(workspaceId, taskId).boardId
                context.api.reorderTaskSteps(
                    workspaceId = workspaceId,
                    taskId = taskId,
                    request = ReorderTaskStepsRequest(orderedStepIds),
                )
                context.refreshBoard(workspaceId, boardId, operation)
            }
    }
