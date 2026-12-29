package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.MoveTaskResult

internal data class BoardTaskMoveProjectionInput(
    val sourceColumnId: Int,
    val intent: BoardTaskMove,
    val receipt: MoveTaskResult,
    val original: BoardTaskSummary,
) {
    val affected = receipt.affectedTasks.associateBy { it.id }
    val moved =
        original.copy(
            category = intent.category,
            positionKey = receipt.task.positionKey,
            tags = if (receipt.task.tagDisplay != null) receipt.task.tags.orEmpty() else receipt.task.tags ?: original.tags,
            tagDisplay =
                receipt.task.tagDisplay ?: original.tagDisplay.takeIf {
                    receipt.task.tags == null || receipt.task.tags == original.tags
                },
        )
}
