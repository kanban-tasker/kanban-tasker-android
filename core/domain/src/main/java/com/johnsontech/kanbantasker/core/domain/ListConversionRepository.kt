package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.ListConversionOperation
import com.johnsontech.kanbantasker.core.model.ListConversionRecovery
import com.johnsontech.kanbantasker.core.model.ListItemConversion

interface ListConversionRepository {
    suspend fun pending(
        owner: CollectionOwner,
        workspaceId: Int,
        listId: Int,
        itemId: Int,
    ): Outcome<ListConversionRecovery?>

    suspend fun submit(
        owner: CollectionOwner,
        conversion: ListItemConversion,
    ): Outcome<KanbanTask>

    /** Read-only reconciliation. An absent/expired receipt never permits another dispatch. */
    suspend fun status(
        owner: CollectionOwner,
        recovery: ListConversionRecovery,
    ): Outcome<ListConversionOperation>
}
