package com.johnsontech.kanbantasker.core.model

data class TaskAttachmentPage(
    val page: CollectionPage<TaskAttachment>,
    val isAnchoredWindow: Boolean,
)
