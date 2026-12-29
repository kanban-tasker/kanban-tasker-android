package com.johnsontech.kanbantasker.core.model

data class QualifiedTaskIdentity(
    val workspaceId: Int,
    val boardId: Int,
    val taskId: Int,
)
