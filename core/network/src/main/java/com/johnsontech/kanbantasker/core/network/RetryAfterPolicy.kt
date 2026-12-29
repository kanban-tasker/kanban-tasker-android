package com.johnsontech.kanbantasker.core.network

import retrofit2.HttpException
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Access GETs may race a Billing change. Delay only the existing read retry, never a payment request. */
fun HttpException.accessReadRetryDelayMillis(): Long =
    if (code() == 503) RetryAfterPolicy.delayMillis(response()?.headers()?.get("Retry-After") ?: "1") else 0L

internal object RetryAfterPolicy {
    private const val DEFAULT_SECONDS = 60L
    private const val MAX_SECONDS = 300L

    fun delayMillis(
        header: String?,
        now: Instant = Instant.now(),
    ): Long {
        val value = header?.trim() ?: return DEFAULT_SECONDS * 1_000
        val seconds = value.toLongOrNull()?.takeIf { it >= 0 } ?: dateDelaySeconds(value, now)
        return (seconds ?: DEFAULT_SECONDS).coerceIn(1, MAX_SECONDS) * 1_000
    }

    private fun dateDelaySeconds(
        value: String,
        now: Instant,
    ): Long? =
        runCatching {
            val deadline = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            // Round upward so an HTTP-date does not retry just before the deadline.
            val duration = Duration.between(now, deadline)
            duration.seconds + if (duration.nano > 0) 1 else 0
        }.getOrNull()
}
