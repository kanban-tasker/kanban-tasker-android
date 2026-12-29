package com.johnsontech.kanbantasker.core.model

data class TaskAttachmentPageQuery(
    val workspaceId: Int,
    val taskId: Int,
    val cursor: String? = null,
    val anchorAttachmentId: Int? = null,
    val beforeAttachmentId: Int? = null,
    val collectionVersion: String? = null,
)
