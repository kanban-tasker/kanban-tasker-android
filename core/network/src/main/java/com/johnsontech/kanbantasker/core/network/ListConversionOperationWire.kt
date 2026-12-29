package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.InstantValue
import kotlinx.serialization.Serializable

@Serializable
data class ListConversionOperationWire(
    val operationId: String,
    val outcome: String,
    val taskId: Int? = null,
    val completedAt: InstantValue? = null,
    val expiresAt: InstantValue? = null,
)
