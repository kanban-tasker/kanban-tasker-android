package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.MoveTaskResult

/** The exact serialized intent and its acknowledgement, not a guessed pre-queue revision. */
internal data class BoardCommittedMove(
    val intent: BoardTaskMove,
    val receipt: MoveTaskResult,
)
