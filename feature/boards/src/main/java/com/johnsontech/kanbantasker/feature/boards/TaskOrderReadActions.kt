package com.johnsontech.kanbantasker.feature.boards

data class TaskOrderReadActions(
    val viewport: (BoardTaskViewport) -> Unit = {},
    val previous: () -> Unit = {},
    val more: () -> Unit = {},
    val refresh: () -> Unit = {},
)
