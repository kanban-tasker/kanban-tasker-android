package com.johnsontech.kanbantasker.core.model

data class BoardTaskSummaryPage(
    val page: CollectionPage<BoardTaskSummary>,
    val isAnchoredWindow: Boolean,
)
