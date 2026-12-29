package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class AiAvailabilityDto(
    val available: Boolean,
    val reason: String?,
    val policyVersion: String,
)
