package com.johnsontech.kanbantasker.core.ui

data class WorkspaceChoiceActions(
    val search: (String) -> Unit = {},
    val loadMore: () -> Unit = {},
    val retry: () -> Unit = {},
    val loadEarlier: () -> Unit = {},
    val startOfList: () -> Unit = {},
    val observe: (WorkspaceChoiceViewport) -> Unit = {},
)
