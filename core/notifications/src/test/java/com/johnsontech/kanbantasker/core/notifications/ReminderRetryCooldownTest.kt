package com.johnsontech.kanbantasker.core.notifications

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock

@OptIn(ExperimentalCoroutinesApi::class)
class ReminderRetryCooldownTest {
    private val stored = mutableMapOf<String, Long>()
    private val editor = mockk<SharedPreferences.Editor>()
    private val preferences = mockk<SharedPreferences>()

    init {
        every { preferences.edit() } returns editor
        every { preferences.all } answers { stored.toMap() }
        every { preferences.getLong(any(), any()) } answers { stored[firstArg()] ?: secondArg() }
        every { editor.putLong(any(), any()) } answers {
            stored[firstArg()] = secondArg()
            editor
        }
        every { editor.remove(any()) } answers {
            stored.remove(firstArg<String>())
            editor
        }
        every { editor.commit() } returns true
    }

    @Test fun recreatedWorkerWaitsRemainingDeadlineWithoutExtendingIt() =
        runTest {
            val clock = mockk<Clock> { every { millis() } answers { 1_000 + testScheduler.currentTime } }
            assertTrue(ReminderRetryCooldown(preferences, clock).record("work-a", 120_000, 600_000))
            testScheduler.advanceTimeBy(30_000)
            assertTrue(ReminderRetryCooldown(preferences, clock).awaitReady("work-a", 600_000))
            assertEquals(120_000, testScheduler.currentTime)
            assertEquals(121_000L, stored["work-a"])
            assertTrue(ReminderRetryCooldown(preferences, clock).awaitReady("work-b", 600_000))
            assertEquals(120_000, testScheduler.currentTime)
            ReminderRetryCooldown(preferences, clock).clear("work-a")
            assertTrue(stored.isEmpty())
        }

    @Test fun expiryBoundsWaitAndExpiredDeadlinesArePruned() =
        runTest {
            val clock = mockk<Clock> { every { millis() } answers { 1_000 + testScheduler.currentTime } }
            stored["old"] = 999
            val cooldown = ReminderRetryCooldown(preferences, clock)
            assertTrue(cooldown.record("current", Long.MAX_VALUE, 11_000))
            assertFalse(stored.containsKey("old"))
            assertTrue(cooldown.awaitReady("current", 11_000))
            assertEquals(10_000, testScheduler.currentTime)
        }

    @Test fun failedPersistenceIsReportedAndClockRollbackIsRebasedWithinBound() =
        runTest {
            val clock = mockk<Clock> { every { millis() } answers { 1_000 + testScheduler.currentTime } }
            val cooldown = ReminderRetryCooldown(preferences, clock)
            every { editor.commit() } returns false
            assertFalse(cooldown.record("current", 500_000, 600_000))
            every { editor.commit() } returns true
            assertTrue(cooldown.awaitReady("current", 600_000))
            assertEquals(300_000, testScheduler.currentTime)
            assertEquals(301_000L, stored["current"])
        }
}
