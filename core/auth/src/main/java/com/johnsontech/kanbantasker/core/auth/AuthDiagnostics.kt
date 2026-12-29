package com.johnsontech.kanbantasker.core.auth

import com.johnsontech.kanbantasker.core.common.AppError

interface AuthDiagnostics {
    fun providerFailure(
        stage: String,
        error: Throwable,
    )

    fun sessionFailure(
        stage: String,
        error: Throwable,
        mappedError: AppError,
    )
}
