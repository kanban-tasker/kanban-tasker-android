package com.johnsontech.kanbantasker.feature.boards

/** Actual visible task identity and displacement, not a server continuation or numeric row index. */
data class BoardTaskViewport(
    val taskId: Int,
    val offset: Int,
    val lastTaskId: Int? = null,
)
