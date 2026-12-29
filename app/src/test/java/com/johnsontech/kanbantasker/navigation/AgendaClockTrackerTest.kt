package com.johnsontech.kanbantasker.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class AgendaClockTrackerTest {
    @Test
    fun midnightRefreshesOnceDespiteDuplicateSystemBroadcasts() {
        val before = ZonedDateTime.parse("2026-11-14T23:59:59-05:00[America/New_York]")
        val tracker = AgendaClockTracker(before)
        assertTrue(tracker.update(before.plusSeconds(1)))
        assertFalse(tracker.update(before.plusSeconds(1)))
        assertFalse(tracker.update(before.plusMinutes(2)))
    }

    @Test
    fun resumeAfterSeveralDaysRefreshesOnce() {
        val before = ZonedDateTime.parse("2026-11-14T12:00:00Z[UTC]")
        val tracker = AgendaClockTracker(before)
        assertTrue(tracker.update(before.plusDays(3)))
        assertFalse(tracker.update(before.plusDays(3).plusMinutes(5)))
    }

    @Test
    fun zoneChangesRefreshEvenWhenTheLocalDateIsUnchanged() {
        val before = ZonedDateTime.parse("2026-11-14T12:00:00Z[UTC]")
        val tracker = AgendaClockTracker(before)
        assertTrue(tracker.update(before.withZoneSameInstant(java.time.ZoneId.of("America/New_York"))))
        assertTrue(tracker.update(before))
    }

    @Test
    fun backwardDateChangeAlsoRefreshes() {
        val before = ZonedDateTime.parse("2026-11-14T12:00:00Z[UTC]")
        assertTrue(AgendaClockTracker(before).update(before.minusDays(1)))
    }

    @Test
    fun ordinaryTicksAndDstFoldDoNotCauseRepeatedNetworkReads() {
        val before = ZonedDateTime.parse("2026-11-01T01:59:00-04:00[America/New_York]")
        val tracker = AgendaClockTracker(before)
        assertFalse(tracker.update(before.plusMinutes(1)))
        assertFalse(tracker.update(before.plusHours(2)))
    }
}
