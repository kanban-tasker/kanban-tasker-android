package com.johnsontech.kanbantasker.core.model

data class ListCatalogPage(
    val page: CollectionPage<ListCatalogItem>,
    val activeCount: Int? = null,
    val archivedCount: Int? = null,
    val isAnchoredWindow: Boolean = false,
    val matchedItemCount: Int? = null,
)
