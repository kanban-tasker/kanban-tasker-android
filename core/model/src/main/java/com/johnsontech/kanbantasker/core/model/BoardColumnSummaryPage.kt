package com.johnsontech.kanbantasker.core.model

data class BoardColumnSummaryPage(
    val page: CollectionPage<BoardColumnSummary>,
    val matchedTaskCount: Long?,
    val isAnchoredWindow: Boolean,
)
