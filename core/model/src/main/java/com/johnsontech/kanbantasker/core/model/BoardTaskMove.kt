package com.johnsontech.kanbantasker.core.model

/** An intent based on real configured-column and neighbor identities at one board revision. */
data class BoardTaskMove(
    val boardId: Int,
    val taskId: Int,
    val effectiveColumnId: Int,
    val category: String,
    val collectionVersion: String,
    val clientMoveId: String,
    val beforeTaskId: Int? = null,
    val afterTaskId: Int? = null,
    /** Receipt expectation only; moving a card does not archive or restore it. */
    val isArchived: Boolean = false,
)
