package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.InstantValue

data class TaskEditorOpenRequest(
    val workspaceId: Int,
    val boardId: Int,
    val taskId: Int?,
    val initialCategory: String? = null,
    val initialStartAt: InstantValue? = null,
    val initialEndAt: InstantValue? = null,
)
