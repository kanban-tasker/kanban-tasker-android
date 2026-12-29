package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.AiAvailability

/** Paying cannot resolve an unknown or denied region; retain unrelated recovery actions. */
internal fun regionalKoraError(
    error: AppError?,
    availability: AiAvailability?,
): AppError? = error.takeUnless { it is AppError.FeatureDenied && availability?.available != true }
