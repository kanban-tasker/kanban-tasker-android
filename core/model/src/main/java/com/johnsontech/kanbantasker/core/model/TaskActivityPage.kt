package com.johnsontech.kanbantasker.core.model

data class TaskActivityPage(
    val page: CollectionPage<TaskActivityEntry>,
    val isAnchoredWindow: Boolean,
)
