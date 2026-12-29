package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.AppError
import java.io.IOException

/** Carries a failed token refresh through OkHttp without misreporting the original 401. */
class SessionRefreshException private constructor(
    val error: AppError,
) : IOException("Session refresh is temporarily unavailable.") {
    companion object {
        fun throwIfTransient(error: AppError) {
            if (error is AppError.RateLimited || error is AppError.Network && error.retryable) {
                throw SessionRefreshException(error)
            }
        }
    }
}
