package com.johnsontech.kanbantasker.core.model

/** A summary collection page, never a complete editable entity or a complete collection. */
data class CollectionPage<T>(
    val items: List<T>,
    val nextCursor: String?,
    val collectionVersion: String,
    val totalCount: Int? = null,
)
