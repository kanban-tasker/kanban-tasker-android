package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.model.AiWorkspaceContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class KoraCalendarContextTest {
    @Test fun localDateCanDifferFromUtcAndUsesLocalMidnightBounds() {
        val context = KoraCalendarContext.describe(clock("2026-11-15T02:00:00Z"))
        assertTrue(context.contains("Device calendar date for this request: 2026-11-14"))
        assertTrue(context.contains("Time zone: America/New_York"))
        assertTrue(context.contains("2026-11-14T05:00:00Z (inclusive) to 2026-11-15T05:00:00Z (exclusive)"))
    }

    @Test fun daylightSavingDaysUseCalendarBoundariesInsteadOfTwentyFourHours() {
        val spring = KoraCalendarContext.describe(clock("2026-03-08T12:00:00Z"))
        val autumn = KoraCalendarContext.describe(clock("2026-11-01T12:00:00Z"))
        assertTrue(spring.contains("2026-03-08T05:00:00Z (inclusive) to 2026-03-09T04:00:00Z (exclusive)"))
        assertTrue(autumn.contains("2026-11-01T04:00:00Z (inclusive) to 2026-11-02T05:00:00Z (exclusive)"))
    }

    @Test fun snapshotOnlyChangesWhenCalendarContextChanges() {
        val morning = prepare("2026-11-15T12:00:00Z")
        val evening = prepare("2026-11-15T23:00:00Z")
        val nextDay = prepare("2026-11-16T05:00:00Z")
        val otherZone = prepare("2026-11-15T12:00:00Z", "Asia/Tokyo")
        assertEquals(morning, evening)
        assertNotEquals(morning, nextDay)
        assertNotEquals(morning, otherZone)
        assertTrue(morning.contains("Device calendar date for this request: 2026-11-15"))
    }

    @Test fun quotedContextIsTheSameCalendarSnapshotPreparedForSending() {
        val prepared = KoraRequestPolicy.prepare(AiWorkspaceContext(1, "Workspace", emptyList()), null, null, "What is due today?")
        assertEquals(prepared.contextMessage, prepared.quoteMessages.first())
        assertTrue(prepared.contextMessage.content.contains("Device calendar date for this request:"))
    }

    private fun prepare(
        instant: String,
        zone: String = "America/New_York",
    ) = KoraWorkspaceContextBuilder.build(
        context = AiWorkspaceContext(1, "Workspace", emptyList()),
        boardId = null,
        clock = clock(instant, zone),
    )

    private fun clock(
        instant: String,
        zone: String = "America/New_York",
    ) = Clock.fixed(Instant.parse(instant), ZoneId.of(zone))
}
