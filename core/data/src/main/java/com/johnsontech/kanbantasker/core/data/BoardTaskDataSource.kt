package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskRequest
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPage
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPageQuery
import com.johnsontech.kanbantasker.core.model.TaskDraft
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.network.ActivityBodyRequest
import com.johnsontech.kanbantasker.core.network.AuthenticatedRequestOwner
import com.johnsontech.kanbantasker.core.network.AuthenticatedRequestOwnership
import com.johnsontech.kanbantasker.core.network.CopyTaskToListRequest
import com.johnsontech.kanbantasker.core.network.StepDraft
import retrofit2.HttpException
import retrofit2.Response

internal class BoardTaskDataSource(
    private val context: BoardDataContext,
) : BoardTaskRepository {
    override suspend fun saveOwnedTask(
        workspaceId: Int,
        draft: TaskDraft,
        expectedOwner: CollectionOwner,
        isAdmitted: () -> Boolean,
    ): Outcome<KanbanTask> {
        var acknowledged: KanbanTask? = null
        var dispatched = false
        val result =
            runCatching {
                context.support.call(expectedOwner = expectedOwner) { operation ->
                    val original = operation.requestOwner()
                    val admission =
                        AuthenticatedRequestOwner(original.accountId, original.generation) {
                            original.ensureCurrent()
                            check(isAdmitted()) { "Task editor selection changed before saving." }
                        }
                    AuthenticatedRequestOwnership.withOwner(admission) {
                        admission.ensureCurrent()
                        dispatched = true
                        val task =
                            if (draft.id == 0) {
                                context.api.createTask(workspaceId, draft)
                            } else {
                                context.api.updateTask(workspaceId, draft.id, draft)
                            }
                        validateTaskReceipt(workspaceId, draft, task)
                        acknowledged = task
                        task
                    }
                }
            }
        // An accepted receipt remains known even if the original presentation/account has retired.
        acknowledged?.let { return Outcome.Success(it) }
        val outcome = result.getOrThrow()
        return if (dispatched && outcome is Outcome.Failure && taskSaveMayBeUncertain(outcome.error)) {
            Outcome.Failure(
                AppError.Conflict("The task save could not be confirmed. Review the task before trying again.", "task_save_uncertain"),
            )
        } else {
            outcome
        }
    }

    private fun validateTaskReceipt(
        workspaceId: Int,
        draft: TaskDraft,
        task: KanbanTask,
    ) {
        require(task.id > 0 && (draft.id == 0 || task.id == draft.id))
        require(task.boardId == draft.boardId)
        require(task.workspaceId == null || task.workspaceId == workspaceId)
    }

    override suspend fun saveTask(
        workspaceId: Int,
        draft: TaskDraft,
    ): Outcome<KanbanTask> =
        context.support.call {
            if (draft.id == 0) context.api.createTask(workspaceId, draft) else context.api.updateTask(workspaceId, draft.id, draft)
        }

    override suspend fun moveTask(
        workspaceId: Int,
        taskId: Int,
        request: MoveTaskRequest,
    ): Outcome<MoveTaskResult> =
        context.support.call {
            // Return only the acknowledged write. The owning screen controls any subsequent read.
            context.api.moveTask(workspaceId, taskId, request)
        }

    override suspend fun archiveTask(
        workspaceId: Int,
        taskId: Int,
    ): Outcome<Unit> = context.support.call { context.api.archiveTask(workspaceId, taskId).requireAcknowledgement() }

    override suspend fun deleteTask(
        workspaceId: Int,
        taskId: Int,
    ): Outcome<Unit> = context.support.call { context.api.deleteTask(workspaceId, taskId).requireAcknowledgement() }

    override suspend fun copyTaskToList(
        workspaceId: Int,
        listId: Int,
        taskId: Int,
    ): Outcome<TaskListItem> {
        var acknowledged: TaskListItem? = null
        val result =
            runCatching {
                context.support.call {
                    val item = context.api.copyTaskToList(workspaceId, listId, CopyTaskToListRequest(taskId))
                    require(item.id > 0 && item.listId == listId)
                    require(item.workspaceId == null || item.workspaceId == workspaceId)
                    acknowledged = item
                    item
                }
            }
        // Preserve only a validated write receipt; the owning editor still fences its publication.
        return acknowledged?.let { Outcome.Success(it) } ?: result.getOrThrow()
    }

    override suspend fun saveStep(
        workspaceId: Int,
        taskId: Int,
        step: TaskStep,
    ): Outcome<TaskStep> = context.support.call { context.persistStep(workspaceId, taskId, step) }

    override suspend fun deleteStep(
        workspaceId: Int,
        taskId: Int,
        stepId: Int,
    ): Outcome<Unit> = context.support.call { context.api.deleteStep(workspaceId, taskId, stepId).requireAcknowledgement() }

    override suspend fun addActivity(
        workspaceId: Int,
        taskId: Int,
        body: String,
    ): Outcome<TaskActivityEntry> =
        context.support.call {
            context.api.addTaskActivity(workspaceId, taskId, ActivityBodyRequest(body))
        }

    override suspend fun updateActivity(
        workspaceId: Int,
        taskId: Int,
        activityId: Int,
        body: String,
    ): Outcome<TaskActivityEntry> =
        context.support.call {
            context.api.updateTaskActivity(workspaceId, taskId, activityId, ActivityBodyRequest(body))
        }

    override suspend fun deleteActivity(
        workspaceId: Int,
        taskId: Int,
        activityId: Int,
    ): Outcome<Unit> = context.support.call { context.api.deleteTaskActivity(workspaceId, taskId, activityId).requireAcknowledgement() }

    override suspend fun attachmentPage(
        owner: CollectionOwner,
        query: TaskAttachmentPageQuery,
    ): Outcome<TaskAttachmentPage> =
        context.support
            .call(expectedOwner = owner) { operation ->
                try {
                    Outcome.Success(TaskAttachmentPageReader(context.api).page(query, operation::ensureCurrent))
                } catch (error: AttachmentCollectionChangedException) {
                    operation.ensureCurrent()
                    Outcome.Failure(AppError.Conflict(requireNotNull(error.message)))
                }
            }.let { result ->
                when (result) {
                    is Outcome.Success -> result.value
                    is Outcome.Failure -> result
                }
            }
}

private fun taskSaveMayBeUncertain(error: AppError) = error is AppError.Network || error is AppError.Unexpected

private fun Response<Unit>.requireAcknowledgement() {
    if (!isSuccessful) throw HttpException(this)
}

private suspend fun BoardDataContext.persistStep(
    workspaceId: Int,
    taskId: Int,
    step: TaskStep,
): TaskStep =
    if (step.id == 0) {
        api.createStep(workspaceId, taskId, step.toDraft(taskId))
    } else {
        api.updateStep(workspaceId, taskId, step.toDraft(taskId))
    }

private fun TaskStep.toDraft(taskId: Int) =
    StepDraft(
        id = id,
        taskId = taskId,
        title = title,
        isComplete = isComplete,
        position = position,
    )
