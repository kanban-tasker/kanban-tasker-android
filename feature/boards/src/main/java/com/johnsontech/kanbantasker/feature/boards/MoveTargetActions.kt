package com.johnsontech.kanbantasker.feature.boards

data class MoveTargetActions(
    val open: (Int) -> Unit = {},
    val close: () -> Unit = {},
    val select: (Int, Long) -> Unit = { _, _ -> },
    val headers: (Boolean, Long) -> Unit = { _, _ -> },
    val tasks: (Boolean, Long) -> Unit = { _, _ -> },
    val viewport: (BoardTaskViewport, Long) -> Unit = { _, _ -> },
    val refresh: (Long) -> Unit = {},
    val move: (MoveTargetIntent) -> Unit = {},
)
