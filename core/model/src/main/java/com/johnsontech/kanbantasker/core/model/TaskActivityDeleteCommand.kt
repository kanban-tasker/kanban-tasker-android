package com.johnsontech.kanbantasker.core.model

data class TaskActivityDeleteCommand(
    val workspaceId: Int,
    val taskId: Int,
    val activityId: Int,
)
