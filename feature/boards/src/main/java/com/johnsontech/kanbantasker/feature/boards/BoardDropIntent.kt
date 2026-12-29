package com.johnsontech.kanbantasker.feature.boards

/** Real IDs from a displayed owned window. No visible indexes are sent to the API. */
data class BoardDropIntent(
    val taskId: Int,
    val targetColumnId: Int,
    val beforeTaskId: Int?,
    val afterTaskId: Int?,
    val readGeneration: Long,
)
