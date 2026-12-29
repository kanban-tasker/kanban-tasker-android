package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskChecklistPage
import com.johnsontech.kanbantasker.core.model.TaskChecklistPageQuery
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskStepAppendCommand
import com.johnsontech.kanbantasker.core.model.TaskStepCompletionCommand
import com.johnsontech.kanbantasker.core.model.TaskStepPositionCommand
import com.johnsontech.kanbantasker.core.model.TaskStepReadQuery
import com.johnsontech.kanbantasker.core.model.TaskStepReceipt
import com.johnsontech.kanbantasker.core.model.TaskStepTitleCommand
import com.johnsontech.kanbantasker.core.network.TaskStepAppendWire
import com.johnsontech.kanbantasker.core.network.TaskStepCompletionWire
import com.johnsontech.kanbantasker.core.network.TaskStepPositionWire
import com.johnsontech.kanbantasker.core.network.TaskStepReceiptWire
import com.johnsontech.kanbantasker.core.network.TaskStepTitleWire
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultTaskChecklistRepository
    @Inject
    constructor(
        private val context: BoardDataContext,
    ) : TaskChecklistRepository {
        override suspend fun page(
            owner: CollectionOwner,
            query: TaskChecklistPageQuery,
        ): Outcome<TaskChecklistPage> =
            context.support
                .call(expectedOwner = owner) { operation ->
                    try {
                        Outcome.Success(TaskChecklistPageReader(context.api).page(query, operation::ensureCurrent))
                    } catch (error: ChecklistCollectionChangedException) {
                        operation.ensureCurrent()
                        Outcome.Failure(AppError.Conflict(requireNotNull(error.message)))
                    }
                }.let { result ->
                    when (result) {
                        is Outcome.Success -> result.value
                        is Outcome.Failure -> result
                    }
                }

        override suspend fun step(
            owner: CollectionOwner,
            query: TaskStepReadQuery,
        ): Outcome<TaskStep> =
            context.support.call(expectedOwner = owner) {
                require(query.workspaceId > 0 && query.taskId > 0 && query.stepId > 0)
                context.api.taskStep(query.workspaceId, query.taskId, query.stepId).also {
                    require(it.id == query.stepId && it.taskId == query.taskId)
                }
            }

        override suspend fun append(
            owner: CollectionOwner,
            command: TaskStepAppendCommand,
        ): Outcome<TaskStepReceipt> =
            mutate(owner, command.taskId, "step-append") {
                require(command.workspaceId > 0 && command.taskId > 0 && command.collectionVersion.isNotBlank())
                val title = command.title.trim()
                require(title.isNotEmpty() && title.length <= 500)
                context.api.appendTaskStep(command.workspaceId, command.taskId, TaskStepAppendWire(title, command.collectionVersion))
            }

        override suspend fun position(
            owner: CollectionOwner,
            command: TaskStepPositionCommand,
        ): Outcome<TaskStepReceipt> =
            mutate(owner, command.taskId, "task-step-position") {
                require(command.workspaceId > 0 && command.taskId > 0 && command.stepId > 0)
                require(command.direction == -1 || command.direction == 1)
                require(command.collectionVersion.isNotBlank())
                context.api
                    .positionTaskStep(
                        command.workspaceId,
                        command.taskId,
                        command.stepId,
                        TaskStepPositionWire(command.direction, command.collectionVersion),
                    ).also { require(it.step.id == command.stepId) }
            }

        private suspend fun mutate(
            owner: CollectionOwner,
            taskId: Int,
            capability: String,
            operation: suspend () -> TaskStepReceiptWire,
        ): Outcome<TaskStepReceipt> {
            var acknowledged: TaskStepReceipt? = null
            val result =
                context.support.call(expectedOwner = owner) { authority ->
                    PagingCapabilitiesReader(context.api).supports(capability)
                    authority.ensureCurrent()
                    operation().let { receipt ->
                        require(receipt.step.id > 0 && receipt.step.taskId == taskId)
                        require(receipt.collectionVersion.isNotBlank())
                        TaskStepReceipt(receipt.step, receipt.collectionVersion).also { acknowledged = it }
                    }
                }
            // An acknowledged mutation is not a failed write because its original presentation retired.
            return acknowledged?.let { Outcome.Success(it) } ?: result
        }

        override suspend fun setCompletion(
            owner: CollectionOwner,
            command: TaskStepCompletionCommand,
        ): Outcome<TaskStep> =
            mutateStep(owner, command.workspaceId, command.taskId, command.stepId) {
                context.api.setTaskStepCompletion(
                    command.workspaceId,
                    command.taskId,
                    command.stepId,
                    TaskStepCompletionWire(command.isComplete),
                )
            }

        override suspend fun rename(
            owner: CollectionOwner,
            command: TaskStepTitleCommand,
        ): Outcome<TaskStep> =
            mutateStep(owner, command.workspaceId, command.taskId, command.stepId) {
                val title = command.title.trim()
                require(title.isNotEmpty() && title.length <= 500)
                context.api.renameTaskStep(
                    command.workspaceId,
                    command.taskId,
                    command.stepId,
                    TaskStepTitleWire(title, command.expectedTitle),
                )
            }

        private suspend fun mutateStep(
            owner: CollectionOwner,
            workspaceId: Int,
            taskId: Int,
            stepId: Int,
            operation: suspend () -> TaskStep,
        ): Outcome<TaskStep> {
            var acknowledged: TaskStep? = null
            val result =
                context.support.call(expectedOwner = owner) {
                    require(workspaceId > 0 && taskId > 0 && stepId > 0)
                    operation().also {
                        require(it.id == stepId && it.taskId == taskId)
                        acknowledged = it
                    }
                }
            return acknowledged?.let { Outcome.Success(it) } ?: result
        }

        override suspend fun delete(
            owner: CollectionOwner,
            query: TaskStepReadQuery,
        ): Outcome<Unit> {
            var acknowledged = false
            val result =
                context.support.call(expectedOwner = owner) {
                    require(query.workspaceId > 0 && query.taskId > 0 && query.stepId > 0)
                    val response = context.api.deleteStep(query.workspaceId, query.taskId, query.stepId)
                    if (!response.isSuccessful) throw HttpException(response)
                    acknowledged = true
                }
            return if (acknowledged) Outcome.Success(Unit) else result
        }
    }
