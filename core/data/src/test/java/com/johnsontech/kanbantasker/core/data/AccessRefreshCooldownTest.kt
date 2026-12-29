package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccessRefreshCooldownTest {
    @Test
    fun `retry taps near the deadline do not extend the cooldown`() =
        runTest {
            var now = 0L
            val cooldown = AccessRefreshCooldown { now }
            cooldown.recordFreshResponse(1, AppError.RateLimited(60_000))
            now = 59_900
            val remaining = checkNotNull(cooldown.remaining(1))
            assertEquals(100L, remaining.retryAfterMillis)
            now = 60_000
            assertNull(cooldown.remaining(1))
        }

    @Test
    fun `fresh longer server deadline extends pacing but shorter one cannot reduce it`() =
        runTest {
            var now = 0L
            val cooldown = AccessRefreshCooldown { now }
            cooldown.recordFreshResponse(1, AppError.RateLimited(10_000))
            now = 1_000
            cooldown.recordFreshResponse(1, AppError.RateLimited(60_000))
            cooldown.recordFreshResponse(1, AppError.RateLimited(1_000))
            assertEquals(60_000L, cooldown.remaining(1)?.retryAfterMillis)
            now = 61_000
            assertNull(cooldown.remaining(1))
        }

    @Test
    fun `account cooldowns are isolated and durations bounded`() =
        runTest {
            var now = 0L
            val cooldown = AccessRefreshCooldown { now }
            cooldown.recordFreshResponse(1, AppError.RateLimited(Long.MAX_VALUE))
            cooldown.recordFreshResponse(2, AppError.RateLimited(-1))
            assertEquals(300_000L, cooldown.remaining(1)?.retryAfterMillis)
            assertEquals(1_000L, cooldown.remaining(2)?.retryAfterMillis)
            assertNull(cooldown.remaining(3))
            now = 1_000
            assertNull(cooldown.remaining(2))
            assertEquals(299_000L, cooldown.remaining(1)?.retryAfterMillis)
        }

    @Test
    fun `stored deadline survives recreation without extending or restoring authority`() =
        runTest {
            var now = 1_000L
            val store = MemoryStore()
            AccessRefreshCooldown(store) { now }.recordFreshResponse(7, AppError.RateLimited(60_000))
            now = 10_000L
            val restarted = AccessRefreshCooldown(store) { now }
            assertEquals(51_000L, restarted.remaining(7)?.retryAfterMillis)
            assertNull(restarted.remaining(8))
            assertEquals(61_000L, store.values[7])
            now = 61_000L
            assertNull(restarted.remaining(7))
        }

    @Test
    fun `restored future deadline is bounded and fresh updates retain the longer deadline`() =
        runTest {
            var now = 1_000L
            val store = MemoryStore()
            store.values[7] = Long.MAX_VALUE
            val cooldown = AccessRefreshCooldown(store) { now }
            assertEquals(300_000L, cooldown.remaining(7)?.retryAfterMillis)
            assertEquals(301_000L, store.values[7])
            now = 300_000L
            cooldown.recordFreshResponse(7, AppError.RateLimited(2_000))
            cooldown.recordFreshResponse(7, AppError.RateLimited(1_000))
            assertEquals(302_000L, store.values[7])
        }

    private class MemoryStore : AccessCooldownStore {
        val values = mutableMapOf<Int, Long>()

        override suspend fun read(accountId: Int): Long? = values[accountId]

        override suspend fun write(
            accountId: Int,
            deadlineEpochMillis: Long,
        ) {
            values[accountId] = deadlineEpochMillis
        }
    }
}
