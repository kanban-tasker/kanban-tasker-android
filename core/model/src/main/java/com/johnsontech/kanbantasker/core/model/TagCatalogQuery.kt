package com.johnsontech.kanbantasker.core.model

data class TagCatalogQuery(
    val query: String = "",
    val cursor: String? = null,
    val anchorTagId: Int? = null,
    val beforeTagId: Int? = null,
    val collectionVersion: String? = null,
)
