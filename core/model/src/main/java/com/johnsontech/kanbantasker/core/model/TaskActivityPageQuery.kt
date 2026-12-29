package com.johnsontech.kanbantasker.core.model

data class TaskActivityPageQuery(
    val workspaceId: Int,
    val taskId: Int,
    val cursor: String? = null,
    val anchorActivityId: Int? = null,
    val beforeActivityId: Int? = null,
    val collectionVersion: String? = null,
)
