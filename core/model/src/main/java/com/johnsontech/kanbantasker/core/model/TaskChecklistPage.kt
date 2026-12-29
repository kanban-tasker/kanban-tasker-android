package com.johnsontech.kanbantasker.core.model

data class TaskChecklistPage(
    val page: CollectionPage<TaskStep>,
    val completedCount: Int?,
    val isAnchoredWindow: Boolean,
)
