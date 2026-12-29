package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class BoardColumnSummaryPageWire(
    val items: List<BoardColumnSummaryWire>,
    val nextCursor: String? = null,
    val collectionVersion: String,
    val totalCount: Int? = null,
    val isAnchoredWindow: Boolean = false,
    val boardColumnCounts: BoardColumnCountsWire? = null,
)
