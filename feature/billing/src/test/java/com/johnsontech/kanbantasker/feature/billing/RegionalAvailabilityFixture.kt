package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository
import com.johnsontech.kanbantasker.core.model.AiAvailability

internal fun allowedAiRegion() = AiAvailabilityRepository { AiAvailability(true, null, "test") }
