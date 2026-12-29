package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.TaskAttachment

data class TaskAttachmentWindowState(
    val items: List<TaskAttachment> = emptyList(),
    val totalCount: Int? = null,
    val collectionVersion: String? = null,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val hasEarlier: Boolean = false,
    val hasMore: Boolean = false,
    val error: AppError? = null,
    val authorityLost: Boolean = false,
    val retryNotBeforeMillis: Long = 0,
    val identity: Long = 0,
)
