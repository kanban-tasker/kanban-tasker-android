package com.johnsontech.kanbantasker.feature.account

import com.johnsontech.kanbantasker.core.common.AppError

sealed interface AccountOperationFeedback {
    data class Success(
        val message: String,
    ) : AccountOperationFeedback

    data class Failure(
        val error: AppError,
    ) : AccountOperationFeedback

    data class PartialFailure(
        val message: String,
        val error: AppError,
    ) : AccountOperationFeedback
}
