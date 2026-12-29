package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.MoveTaskRequest

/** A bounded presentation overlay; never a fabricated editable task or a mutated read window. */
data class BoardPendingMove(
    val originalTask: BoardTaskSummary,
    val sourceColumnId: Int,
    val targetColumnId: Int,
    val request: MoveTaskRequest,
) {
    val transactionId: String get() = request.clientMoveId
}
