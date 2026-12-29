package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class TaskStepCountsWire(
    val completedCount: Int,
)
