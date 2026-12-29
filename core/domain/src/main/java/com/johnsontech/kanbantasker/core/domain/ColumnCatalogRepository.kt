package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnPage
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnPageQuery
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnSelection
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnSelectionQuery
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.flow.Flow

interface ColumnCatalogRepository {
    val collectionOwner: Flow<CollectionOwner?>

    suspend fun window(
        workspaceId: Int,
        boardId: Int,
        query: ConfiguredColumnPageQuery,
        expectedOwner: CollectionOwner,
    ): Outcome<ConfiguredColumnPage> = Outcome.Failure(AppError.FeatureDenied("Configured column windows are unavailable."))

    suspend fun selection(
        workspaceId: Int,
        boardId: Int,
        query: ConfiguredColumnSelectionQuery,
        expectedOwner: CollectionOwner,
    ): Outcome<ConfiguredColumnSelection> = Outcome.Failure(AppError.FeatureDenied("Configured column selection is unavailable."))

    suspend fun page(
        workspaceId: Int,
        boardId: Int,
        query: String,
        cursor: String?,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<CollectionPage<KanbanColumn>>

    suspend fun detail(
        workspaceId: Int,
        boardId: Int,
        columnId: Int,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<KanbanColumn>

    suspend fun named(
        workspaceId: Int,
        boardId: Int,
        name: String,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<KanbanColumn?>
}
