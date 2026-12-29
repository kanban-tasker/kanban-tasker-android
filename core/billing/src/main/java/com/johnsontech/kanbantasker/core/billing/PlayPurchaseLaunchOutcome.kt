package com.johnsontech.kanbantasker.core.billing

import com.johnsontech.kanbantasker.core.common.Outcome

internal suspend fun <T> Outcome<T>.valueOrReportPurchaseFailure(report: suspend (String) -> Unit): T? =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> {
            report(error.message)
            null
        }
    }
