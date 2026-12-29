package com.johnsontech.kanbantasker.core.auth

import com.johnsontech.kanbantasker.core.common.AppError
import java.time.Clock

/** The app-private, backup-excluded token envelope owns the deadline, including after process recreation. */
internal class SessionRefreshCooldown(
    private val clock: Clock,
    private val store: EncryptedSessionStore,
) {
    suspend fun remaining(refreshToken: String): AppError.RateLimited? {
        val now = clock.millis()
        val storedRemaining = store.refreshCooldown(refreshToken) - now
        val remaining = storedRemaining.coerceAtMost(MAX_COOLDOWN_MILLIS)
        if (storedRemaining > MAX_COOLDOWN_MILLIS) store.recordRefreshCooldown(refreshToken, now + remaining)
        return if (remaining > 0) AppError.RateLimited(remaining) else null
    }

    suspend fun record(
        refreshToken: String,
        error: AppError,
    ) {
        if (error !is AppError.RateLimited) return
        val now = clock.millis()
        store.recordRefreshCooldown(refreshToken, now + error.retryAfterMillis.coerceIn(0, Long.MAX_VALUE - now))
    }

    private companion object {
        // Network RetryAfterPolicy caps server-provided delays at five minutes.
        const val MAX_COOLDOWN_MILLIS = 300_000L
    }
}
