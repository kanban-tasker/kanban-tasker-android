package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import kotlinx.coroutines.flow.Flow

enum class TaskMutationKind {
    TASK_SAVED,
    TASK_DELETED,
    CHECKLIST_CHANGED,
}

data class TaskMutationSignal(
    val workspaceId: Int,
    val taskId: Int,
    val originBoardId: Int?,
    val destinationBoardId: Int?,
    val kind: TaskMutationKind,
)

interface TaskMutationSignals {
    val events: Flow<TaskMutationSignal>

    suspend fun publish(signal: TaskMutationSignal)
}

interface TaskChecklistOrderRepository {
    suspend fun reorderSteps(
        workspaceId: Int,
        taskId: Int,
        orderedStepIds: List<Int>,
    ): Outcome<Unit>
}
