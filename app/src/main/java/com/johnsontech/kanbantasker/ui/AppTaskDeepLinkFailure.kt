package com.johnsontech.kanbantasker.ui

import com.johnsontech.kanbantasker.core.common.AppError

data class AppTaskDeepLinkFailure(
    val requestId: Long,
    val message: String,
) : AppTaskDeepLinkNotice

internal fun taskLinkFailureMessage(error: AppError): String =
    when (error) {
        is AppError.RateLimited -> "Please wait a moment, then try opening this task link again."
        is AppError.Authentication -> "Sign in again, then reopen this task link."
        is AppError.Network, is AppError.Storage, is AppError.Unexpected ->
            "Couldn't open this task. Check your connection and try opening the link again."
        is AppError.Access, is AppError.Validation, is AppError.NotFound ->
            "This task or its workspace is no longer available to this account."
        is AppError.FeatureDenied -> "This task can't be opened with your current access. Check Account and try again."
        is AppError.Conflict -> "This task couldn't be opened because its state changed. Try opening the link again."
    }
