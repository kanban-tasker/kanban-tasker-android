package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError

internal data class ListPageControlState(
    val loading: Boolean,
    val error: AppError?,
)
