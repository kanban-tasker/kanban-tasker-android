package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TagCatalogPage
import com.johnsontech.kanbantasker.core.model.TagCatalogQuery
import kotlinx.coroutines.flow.Flow

interface TagCatalogRepository {
    val collectionOwner: Flow<CollectionOwner?>

    suspend fun page(
        workspaceId: Int,
        query: TagCatalogQuery,
        expectedOwner: CollectionOwner,
    ): Outcome<TagCatalogPage>
}
