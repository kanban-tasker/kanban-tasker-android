package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery

/** Immutable input for an all-columns receipt plan, before any actor is changed. */
internal data class BoardTaskWindowMoveContext(
    val query: BoardTaskPageQuery?,
    val state: BoardTaskWindowState,
    val viewport: BoardTaskViewport?,
    val pins: Set<Int>,
)
