package com.johnsontech.kanbantasker.feature.lists

internal data class ListItemRowActions(
    val toggle: () -> Unit,
    val edit: () -> Unit,
    val delete: () -> Unit,
    val moveUp: () -> Unit,
    val moveDown: () -> Unit,
    val convert: () -> Unit,
)
