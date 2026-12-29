package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner

/** Route metadata and independently bounded read models; never a complete editable snapshot. */
data class BoardReadState(
    val board: Board? = null,
    val headers: BoardHeaderWindowState = BoardHeaderWindowState(),
    val tasks: BoardTaskWindowsState = BoardTaskWindowsState(),
    val loading: Boolean = false,
    val error: AppError? = null,
    val generation: Long = 0,
    val retryNotBeforeMillis: Long = 0,
    val owner: CollectionOwner? = null,
)
