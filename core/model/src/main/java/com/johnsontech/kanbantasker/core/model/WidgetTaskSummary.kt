package com.johnsontech.kanbantasker.core.model

data class WidgetTaskSummary(
    val identity: QualifiedTaskIdentity,
    val title: String,
    val dueAt: InstantValue?,
    val priority: Priority,
    val completedChecklistCount: Int,
    val checklistCount: Int,
)
