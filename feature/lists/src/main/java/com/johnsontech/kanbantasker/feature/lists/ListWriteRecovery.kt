package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError

internal fun AppError.isUncertainListWrite(): Boolean =
    when (this) {
        is AppError.Network, is AppError.Unexpected, is AppError.Storage,
        is AppError.Authentication, is AppError.Access,
        -> true
        else -> false
    }
