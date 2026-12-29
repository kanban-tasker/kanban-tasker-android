package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import kotlinx.coroutines.flow.Flow

interface BoardTaskMoveRepository {
    val collectionOwner: Flow<CollectionOwner?>

    /** Sends once; an uncertain response must be reconciled by reading, never replaying the write. */
    suspend fun move(
        workspaceId: Int,
        intent: BoardTaskMove,
        expectedOwner: CollectionOwner,
    ): Outcome<MoveTaskResult>
}
