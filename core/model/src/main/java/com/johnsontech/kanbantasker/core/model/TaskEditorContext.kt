package com.johnsontech.kanbantasker.core.model

/** Authorized route board scalar. Catalog discovery and selected proofs are independently owned. */
data class TaskEditorContext(
    val board: Board,
    val columns: List<KanbanColumn> = emptyList(),
    val tags: List<TaskTag> = emptyList(),
)
