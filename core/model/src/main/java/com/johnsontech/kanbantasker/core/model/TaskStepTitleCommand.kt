package com.johnsontech.kanbantasker.core.model

data class TaskStepTitleCommand(
    val workspaceId: Int,
    val taskId: Int,
    val stepId: Int,
    val title: String,
    val expectedTitle: String,
)
