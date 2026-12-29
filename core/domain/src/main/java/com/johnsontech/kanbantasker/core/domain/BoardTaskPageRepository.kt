package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.flow.Flow

interface BoardTaskPageRepository {
    val collectionOwner: Flow<CollectionOwner?>

    suspend fun page(
        workspaceId: Int,
        query: BoardTaskPageQuery,
        expectedOwner: CollectionOwner,
    ): Outcome<BoardTaskSummaryPage>
}
