package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskActivityRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskActivityCreateCommand
import com.johnsontech.kanbantasker.core.model.TaskActivityDeleteCommand
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskActivityPage
import com.johnsontech.kanbantasker.core.model.TaskActivityPageQuery
import com.johnsontech.kanbantasker.core.model.TaskActivityUpdateCommand
import com.johnsontech.kanbantasker.core.network.ActivityBodyRequest
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultTaskActivityRepository
    @Inject
    constructor(
        private val context: BoardDataContext,
    ) : TaskActivityRepository {
        override suspend fun page(
            owner: CollectionOwner,
            query: TaskActivityPageQuery,
        ): Outcome<TaskActivityPage> =
            context.support
                .call(expectedOwner = owner) { operation ->
                    try {
                        Outcome.Success(TaskActivityPageReader(context.api).page(query, operation::ensureCurrent))
                    } catch (error: ActivityCollectionChangedException) {
                        operation.ensureCurrent()
                        Outcome.Failure(AppError.Conflict(requireNotNull(error.message)))
                    }
                }.let { result ->
                    when (result) {
                        is Outcome.Success -> result.value
                        is Outcome.Failure -> result
                    }
                }

        override suspend fun add(
            owner: CollectionOwner,
            command: TaskActivityCreateCommand,
        ): Outcome<TaskActivityEntry> =
            mutate(owner, command.taskId) {
                require(command.workspaceId > 0 && command.taskId > 0)
                context.api.addTaskActivity(command.workspaceId, command.taskId, ActivityBodyRequest(normalizeBody(command.body)))
            }

        override suspend fun update(
            owner: CollectionOwner,
            command: TaskActivityUpdateCommand,
        ): Outcome<TaskActivityEntry> =
            mutate(owner, command.taskId) {
                require(command.workspaceId > 0 && command.taskId > 0 && command.activityId > 0)
                context.api
                    .updateTaskActivity(
                        command.workspaceId,
                        command.taskId,
                        command.activityId,
                        ActivityBodyRequest(normalizeBody(command.body)),
                    ).also { require(it.id == command.activityId) }
            }

        override suspend fun delete(
            owner: CollectionOwner,
            command: TaskActivityDeleteCommand,
        ): Outcome<Unit> {
            var acknowledged = false
            val result =
                context.support.call(expectedOwner = owner) {
                    require(command.workspaceId > 0 && command.taskId > 0 && command.activityId > 0)
                    val response = context.api.deleteTaskActivity(command.workspaceId, command.taskId, command.activityId)
                    if (!response.isSuccessful) throw HttpException(response)
                    acknowledged = true
                }
            return if (acknowledged) Outcome.Success(Unit) else result
        }

        private suspend fun mutate(
            owner: CollectionOwner,
            taskId: Int,
            operation: suspend () -> TaskActivityEntry,
        ): Outcome<TaskActivityEntry> {
            var acknowledged: TaskActivityEntry? = null
            val result =
                context.support.call(expectedOwner = owner) {
                    operation().also { entry ->
                        require(entry.id > 0 && entry.taskId == taskId && entry.deletedAt == null)
                        acknowledged = entry
                    }
                }
            return acknowledged?.let { Outcome.Success(it) } ?: result
        }

        private fun normalizeBody(body: String): String = body.trim().also { require(it.isNotEmpty()) }
    }
