package com.johnsontech.kanbantasker.core.model

/** Bounded card display data. Never use this as a complete editable task or persist it as one. */
data class BoardTaskSummary(
    val id: Int,
    val boardId: Int,
    val title: String,
    val descriptionPreview: String,
    val category: String,
    val positionKey: Long,
    val colorKey: String,
    val tags: String,
    val isArchived: Boolean,
    val isTitleCollapsed: Boolean,
    val startAt: InstantValue?,
    val dueAt: InstantValue?,
    val endAt: InstantValue?,
    val finishedAt: InstantValue?,
    val stepCount: Int,
    val completedStepCount: Int,
    val attachmentCount: Int,
    val recurrenceKind: String,
    val stepPreview: List<BoardTaskStepPreview>,
    val tagDisplay: List<TagDisplay>? = null,
)
