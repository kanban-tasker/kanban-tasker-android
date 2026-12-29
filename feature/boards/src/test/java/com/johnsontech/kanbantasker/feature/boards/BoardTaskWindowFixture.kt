package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardTaskSummary

internal fun windowSummary(
    id: Int,
    columnId: Int = 3,
) = BoardTaskSummary(
    id,
    2,
    "Task $id",
    "preview",
    "Column $columnId",
    id.toLong(),
    "None",
    "",
    false,
    false,
    null,
    null,
    null,
    null,
    0,
    0,
    0,
    "None",
    emptyList(),
)
