package com.johnsontech.kanbantasker.feature.boards

internal data class BoardItemActions(
    val open: () -> Unit,
    val edit: () -> Unit,
    val archive: () -> Unit,
)
