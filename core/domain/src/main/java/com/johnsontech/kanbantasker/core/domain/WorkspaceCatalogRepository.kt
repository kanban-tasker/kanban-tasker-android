package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
import kotlinx.coroutines.flow.Flow

interface WorkspaceCatalogRepository {
    val collectionOwner: Flow<CollectionOwner?>

    /** Reauthorize one workspace without changing the globally selected workspace. */
    suspend fun metadata(
        workspaceId: Int,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<Workspace>

    suspend fun page(
        query: WorkspaceCatalogQuery,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<WorkspaceCatalogPage>
}
