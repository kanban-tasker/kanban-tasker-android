package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardColumnSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.flow.Flow

interface BoardColumnPageRepository {
    val collectionOwner: Flow<CollectionOwner?>

    suspend fun page(
        workspaceId: Int,
        boardId: Int,
        query: BoardColumnPageQuery,
        expectedOwner: CollectionOwner,
    ): Outcome<BoardColumnSummaryPage>
}
