package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.model.Board

internal fun boardContextLabel(
    boardId: Int?,
    boards: List<Board>,
): String = boardId?.let { id -> boards.firstOrNull { it.id == id }?.name ?: "Unavailable board ($id)" } ?: "All boards"
