package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.BoardColumnMutation
import com.johnsontech.kanbantasker.core.model.BoardColumnMutationResult
import com.johnsontech.kanbantasker.core.model.CollectionOwner

interface BoardColumnMutationRepository {
    suspend fun mutate(
        workspaceId: Int,
        intent: BoardColumnMutation,
        expectedOwner: CollectionOwner,
    ): Outcome<BoardColumnMutationResult>
}
