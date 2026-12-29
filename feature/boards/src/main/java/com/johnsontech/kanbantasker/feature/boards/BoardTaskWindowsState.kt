package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError

/** At most eight composed/pinned columns, each containing at most 300 actual summaries. */
data class BoardTaskWindowsState(
    val generation: Long = 0,
    val columns: Map<Int, BoardTaskWindowEntry> = emptyMap(),
    val error: AppError? = null,
)

data class BoardTaskWindowEntry(
    val token: Long,
    val window: BoardTaskWindowState,
    val initialViewport: BoardTaskViewport? = null,
)
