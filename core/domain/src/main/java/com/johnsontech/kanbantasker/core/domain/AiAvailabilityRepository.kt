package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.model.AiAvailability

fun interface AiAvailabilityRepository {
    suspend fun check(): AiAvailability
}
