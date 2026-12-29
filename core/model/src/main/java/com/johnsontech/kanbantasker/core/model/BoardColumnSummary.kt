package com.johnsontech.kanbantasker.core.model

/** Complete configured-column metadata with server-counted filtered membership; no task enumeration. */
data class BoardColumnSummary(
    val column: KanbanColumn,
    val taskCount: Long,
    val defaultCategory: String,
)
