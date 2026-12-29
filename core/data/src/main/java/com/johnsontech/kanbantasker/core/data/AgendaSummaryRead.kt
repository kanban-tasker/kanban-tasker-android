package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.network.agendaSummaryRetryDelayMillis
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import retrofit2.HttpException

/** Repeat only an initial agenda GET racing a Billing change, under the original deadline and owner. */
internal suspend fun <T> readAgendaSummary(
    ensureCurrent: () -> Unit,
    initial: Boolean,
    read: suspend () -> T,
): T =
    try {
        read()
    } catch (failure: HttpException) {
        if (!initial) throw failure
        val waitMillis = failure.agendaSummaryRetryDelayMillis() ?: throw failure
        ensureCurrent()
        delay(waitMillis)
        currentCoroutineContext().ensureActive()
        ensureCurrent()
        read()
    }
