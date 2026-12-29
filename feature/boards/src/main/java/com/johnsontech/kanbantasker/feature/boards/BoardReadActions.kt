package com.johnsontech.kanbantasker.feature.boards

/** Callbacks carry the real route/actor epoch rather than a retained list index. */
data class BoardReadActions(
    val visible: (Set<Int>, Long) -> Unit = { _, _ -> },
    val viewport: (Int, Long, BoardTaskViewport) -> Unit = { _, _, _ -> },
    val tasks: (Int, Long, Boolean) -> Unit = { _, _, _ -> },
    val retryTasks: (Int, Long) -> Unit = { _, _ -> },
    val headerViewport: (Int, Int, Long) -> Unit = { _, _, _ -> },
    val headers: (Boolean, Long) -> Unit = { _, _ -> },
    val focused: (Set<Int>, Long) -> Unit = { _, _ -> },
    val retryTags: () -> Unit = {},
    val restoreViewport: (Int, Long, BoardTaskViewport) -> Unit = { _, _, _ -> },
)
