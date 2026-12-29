package com.johnsontech.kanbantasker.core.model

data class TaskActivityUpdateCommand(
    val workspaceId: Int,
    val taskId: Int,
    val activityId: Int,
    val body: String,
)
