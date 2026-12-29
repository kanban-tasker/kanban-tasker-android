package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class CollectionPageWire<T>(
    val items: List<T>,
    val nextCursor: String? = null,
    val collectionVersion: String,
    val totalCount: Int? = null,
    val projectionId: String? = null,
    val isAnchoredWindow: Boolean = false,
    val stepCounts: TaskStepCountsWire? = null,
    val tagDisplay: List<TagDisplayWire>? = null,
)
