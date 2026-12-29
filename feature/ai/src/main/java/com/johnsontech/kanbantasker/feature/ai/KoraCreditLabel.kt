package com.johnsontech.kanbantasker.feature.ai

internal fun koraCreditLabel(
    credits: Int?,
    includeAvailableSuffix: Boolean = false,
): String =
    when {
        credits == null -> "Loading…"
        includeAvailableSuffix -> "$credits credits available"
        else -> "$credits credits"
    }
