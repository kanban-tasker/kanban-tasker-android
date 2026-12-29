package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.serialization.Serializable

@Serializable
data class TaskCatalogItemWire(
    val id: Int,
    val boardId: Int,
    val title: String,
    val category: String,
    val positionKey: Long,
    val isArchived: Boolean,
    val stepCount: Int,
    val completedStepCount: Int,
    val metadata: KanbanTask? = null,
)
