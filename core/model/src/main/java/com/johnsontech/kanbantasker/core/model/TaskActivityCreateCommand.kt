package com.johnsontech.kanbantasker.core.model

data class TaskActivityCreateCommand(
    val workspaceId: Int,
    val taskId: Int,
    val body: String,
)
