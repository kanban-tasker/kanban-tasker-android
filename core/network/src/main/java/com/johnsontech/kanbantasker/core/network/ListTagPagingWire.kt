package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class ListTagGroupPageWire(
    val items: List<ListTagGroupWire>,
    val collectionVersion: String,
    val nextCursor: String? = null,
    val totalCount: Int? = null,
    val listTagGroupCounts: ListTagGroupCountsWire? = null,
)

@Serializable
data class ListTagGroupWire(
    val groupHandle: String,
    val isUntagged: Boolean,
    val displayValue: String,
    val itemCount: Int,
    val groupKey: String? = null,
)

@Serializable
data class ListTagGroupCountsWire(
    val uniqueItemCount: Int,
    val membershipCount: Int,
    val groupCount: Int,
)
