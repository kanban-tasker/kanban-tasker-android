package com.johnsontech.kanbantasker.feature.boards

/** Exact visible picker ownership and real neighbors, never indexes in a filtered board. */
data class MoveTargetIntent(
    val taskId: Int,
    val columnId: Int,
    val beforeTaskId: Int?,
    val afterTaskId: Int?,
    val generation: Long,
    val targetToken: Long,
)
