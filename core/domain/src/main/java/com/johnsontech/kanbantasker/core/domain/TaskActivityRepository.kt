package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskActivityCreateCommand
import com.johnsontech.kanbantasker.core.model.TaskActivityDeleteCommand
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskActivityPage
import com.johnsontech.kanbantasker.core.model.TaskActivityPageQuery
import com.johnsontech.kanbantasker.core.model.TaskActivityUpdateCommand

interface TaskActivityRepository {
    suspend fun page(
        owner: CollectionOwner,
        query: TaskActivityPageQuery,
    ): Outcome<TaskActivityPage>

    suspend fun add(
        owner: CollectionOwner,
        command: TaskActivityCreateCommand,
    ): Outcome<TaskActivityEntry>

    suspend fun update(
        owner: CollectionOwner,
        command: TaskActivityUpdateCommand,
    ): Outcome<TaskActivityEntry>

    suspend fun delete(
        owner: CollectionOwner,
        command: TaskActivityDeleteCommand,
    ): Outcome<Unit>
}
