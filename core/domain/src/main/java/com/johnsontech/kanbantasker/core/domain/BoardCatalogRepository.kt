package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.flow.Flow

interface BoardCatalogRepository {
    val collectionOwner: Flow<CollectionOwner?>

    // Keep the established optional query arguments source-compatible while pinning request authority.
    @Suppress("LongParameterList")
    suspend fun page(
        workspaceId: Int,
        query: String,
        cursor: String?,
        includeArchived: Boolean = true,
        anchorBoardId: Int? = null,
        expectedOwner: CollectionOwner? = null,
        beforeBoardId: Int? = null,
    ): Outcome<BoardCatalogPage>

    suspend fun metadata(
        workspaceId: Int,
        boardId: Int,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<Board>
}
