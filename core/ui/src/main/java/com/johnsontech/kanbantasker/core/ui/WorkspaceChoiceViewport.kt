package com.johnsontech.kanbantasker.core.ui

data class WorkspaceChoiceViewport(
    val workspaceId: Int,
    val scrollOffset: Int,
    val readerGeneration: Long,
    val publication: Long,
)
