package com.johnsontech.kanbantasker.core.model

data class TaskStepCompletionCommand(
    val workspaceId: Int,
    val taskId: Int,
    val stepId: Int,
    val isComplete: Boolean,
)
