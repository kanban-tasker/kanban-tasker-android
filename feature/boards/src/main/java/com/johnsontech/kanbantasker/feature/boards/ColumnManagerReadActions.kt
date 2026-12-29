package com.johnsontech.kanbantasker.feature.boards

data class ColumnManagerReadActions(
    val read: (Boolean, Long) -> Unit = { _, _ -> },
    val refresh: (Long) -> Unit = {},
)
