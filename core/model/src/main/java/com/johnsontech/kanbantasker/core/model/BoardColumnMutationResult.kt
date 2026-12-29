package com.johnsontech.kanbantasker.core.model

/** Only the changed scalar record and committed revision; no whole-board reload. */
data class BoardColumnMutationResult(
    val column: KanbanColumn?,
    val collectionVersion: String,
)
