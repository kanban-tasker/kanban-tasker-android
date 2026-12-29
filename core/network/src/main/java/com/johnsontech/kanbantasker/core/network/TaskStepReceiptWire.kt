package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.TaskStep
import kotlinx.serialization.Serializable

@Serializable
data class TaskStepReceiptWire(
    val step: TaskStep,
    val collectionVersion: String,
)
