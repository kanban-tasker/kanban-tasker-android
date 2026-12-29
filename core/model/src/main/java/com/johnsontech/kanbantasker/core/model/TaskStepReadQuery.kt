package com.johnsontech.kanbantasker.core.model

data class TaskStepReadQuery(
    val workspaceId: Int,
    val taskId: Int,
    val stepId: Int,
)
