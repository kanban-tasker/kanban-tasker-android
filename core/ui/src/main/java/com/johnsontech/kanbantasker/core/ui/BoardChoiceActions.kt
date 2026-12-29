package com.johnsontech.kanbantasker.core.ui

data class BoardChoiceActions(
    val search: (String) -> Unit = {},
    val loadMore: () -> Unit = {},
    val retry: () -> Unit = {},
    val loadEarlier: () -> Unit = {},
    val observe: (BoardChoiceViewport) -> Unit = {},
)
