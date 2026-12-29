package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class TaskStepCompletionWire(
    val isComplete: Boolean,
)

@Serializable
data class TaskStepTitleWire(
    val title: String,
    val expectedTitle: String,
)
