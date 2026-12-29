package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class TaskStepPositionWire(
    val direction: Int,
    val collectionVersion: String,
)
