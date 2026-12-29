package com.johnsontech.kanbantasker.core.notifications

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Clock

/** Stores only a WorkManager UUID and deadline; no account data or notification content. */
internal class ReminderRetryCooldown(
    private val preferences: SharedPreferences,
    private val clock: Clock,
) {
    suspend fun awaitReady(
        workId: String,
        expiresAt: Long,
    ): Boolean {
        val storedDeadline = withContext(Dispatchers.IO) { preferences.getLong(workId, 0) }
        val deadline = minOf(storedDeadline, clock.millis() + MAX_WAIT_MILLIS, expiresAt)
        if (storedDeadline > deadline && !record(workId, MAX_WAIT_MILLIS, expiresAt)) {
            throw IOException("Reminder cooldown could not be stored safely.")
        }
        val remaining = (minOf(deadline, expiresAt) - clock.millis()).coerceIn(0, MAX_WAIT_MILLIS)
        delay(remaining)
        return clock.millis() >= deadline
    }

    suspend fun record(
        workId: String,
        retryAfterMillis: Long,
        expiresAt: Long,
    ): Boolean =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val now = clock.millis()
                val wait = retryAfterMillis.coerceIn(0, (expiresAt - now).coerceAtLeast(0))
                val editor = preferences.edit()
                preferences.all.forEach { (key, value) ->
                    if (value is Long && value <= now) editor.remove(key)
                }
                editor.putLong(workId, now + wait).commit()
            }
        }

    suspend fun clear(workId: String) = withContext(Dispatchers.IO) { preferences.edit().remove(workId).commit() }

    companion object {
        const val PREFERENCES = "reminder_retry_cooldown"
        private const val MAX_WAIT_MILLIS = 300_000L
        private val lock = Any()
    }
}
