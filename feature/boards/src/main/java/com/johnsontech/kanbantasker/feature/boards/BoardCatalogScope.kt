package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.CollectionOwner

internal data class BoardCatalogScope(
    val owner: CollectionOwner,
    val workspaceId: Int,
)
