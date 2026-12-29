package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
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

interface TaskChecklistRepository {
    suspend fun page(
        owner: CollectionOwner,
        query: TaskChecklistPageQuery,
    ): Outcome<TaskChecklistPage>

    suspend fun step(
        owner: CollectionOwner,
        query: TaskStepReadQuery,
    ): Outcome<TaskStep>

    suspend fun append(
        owner: CollectionOwner,
        command: TaskStepAppendCommand,
    ): Outcome<TaskStepReceipt>

    suspend fun position(
        owner: CollectionOwner,
        command: TaskStepPositionCommand,
    ): Outcome<TaskStepReceipt>

    suspend fun setCompletion(
        owner: CollectionOwner,
        command: TaskStepCompletionCommand,
    ): Outcome<TaskStep>

    suspend fun rename(
        owner: CollectionOwner,
        command: TaskStepTitleCommand,
    ): Outcome<TaskStep>

    suspend fun delete(
        owner: CollectionOwner,
        query: TaskStepReadQuery,
    ): Outcome<Unit>
}
