package com.johnsontech.kanbantasker.core.model

data class TagCatalogPage(
    val page: CollectionPage<TaskTag>,
    val isAnchoredWindow: Boolean,
)
