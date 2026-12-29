package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class TaskStepAppendWire(
    val title: String,
    val collectionVersion: String,
)
