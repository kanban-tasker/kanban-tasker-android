package com.johnsontech.kanbantasker.core.model

data class TaskStepAppendCommand(
    val workspaceId: Int,
    val taskId: Int,
    val title: String,
    val collectionVersion: String,
)
