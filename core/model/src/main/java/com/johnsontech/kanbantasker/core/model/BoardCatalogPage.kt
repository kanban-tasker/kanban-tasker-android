package com.johnsontech.kanbantasker.core.model

data class BoardCatalogPage(
    val page: CollectionPage<BoardCatalogItem>,
    val activeCount: Int? = null,
    val archivedCount: Int? = null,
    val isAnchoredWindow: Boolean = false,
)
