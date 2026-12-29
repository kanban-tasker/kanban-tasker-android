package com.johnsontech.kanbantasker.core.ui

data class ColumnChoiceActions(
    val search: (String) -> Unit = {},
    val loadMore: () -> Unit = {},
    val retry: () -> Unit = {},
)
