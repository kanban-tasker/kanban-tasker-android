package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Request pacing only, never cached authority. Reauthentication and restart cannot bypass it. */
@Singleton
class AccessRefreshCooldown internal constructor(
    private val store: AccessCooldownStore? = null,
    private val nowMillis: () -> Long,
) {
    @Inject
    constructor(store: PreferencesAccessCooldownStore) : this(store, System::currentTimeMillis)

    private val mutex = Mutex()
    private val deadlines = mutableMapOf<Int, Long>()

    suspend fun remaining(accountId: Int): AppError.RateLimited? =
        mutex.withLock {
            val now = nowMillis()
            deadline(accountId, now)?.let { AppError.RateLimited(it - now) }
        }

    suspend fun recordFreshResponse(
        accountId: Int,
        error: AppError.RateLimited,
    ) {
        mutex.withLock {
            val now = nowMillis()
            val next = now + error.retryAfterMillis.coerceIn(1_000, MAX_DELAY_MILLIS)
            val current = deadline(accountId, now) ?: next
            deadlines[accountId] = maxOf(current, next)
            store?.write(accountId, checkNotNull(deadlines[accountId]))
        }
    }

    private suspend fun deadline(
        accountId: Int,
        now: Long,
    ): Long? {
        deadlines.entries.removeAll { it.value <= now }
        val saved = deadlines[accountId] ?: store?.read(accountId) ?: return null
        if (saved <= now) return null
        // Bound a restored deadline after a device clock change or corrupt future value.
        val bounded = minOf(saved, now + MAX_DELAY_MILLIS)
        deadlines[accountId] = bounded
        if (bounded != saved) store?.write(accountId, bounded)
        return bounded
    }

    private companion object {
        const val MAX_DELAY_MILLIS = 300_000L
    }
}
