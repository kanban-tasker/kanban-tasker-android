package com.johnsontech.kanbantasker.core.model

data class TaskStepPositionCommand(
    val workspaceId: Int,
    val taskId: Int,
    val stepId: Int,
    val direction: Int,
    val collectionVersion: String,
)
