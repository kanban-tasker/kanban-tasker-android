package com.johnsontech.kanbantasker.core.model

data class TaskChecklistPageQuery(
    val workspaceId: Int,
    val taskId: Int,
    val cursor: String? = null,
    val anchorStepId: Int? = null,
    val beforeStepId: Int? = null,
    val collectionVersion: String? = null,
    val pageSize: Int = 50,
)
