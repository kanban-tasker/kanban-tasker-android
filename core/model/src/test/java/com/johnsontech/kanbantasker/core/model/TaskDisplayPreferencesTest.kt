package com.johnsontech.kanbantasker.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskDisplayPreferencesTest {
    @Test fun `compact defaults hide descriptions independently of configured detailed limit`() {
        val defaults = TaskDisplayPreferences()
        assertEquals(2, defaults.boardDescriptionLines)
        assertEquals(4, defaults.agendaDescriptionLines)
        AgendaDisplayPage.entries.forEach { assertEquals(0, defaults.descriptionLines(it)) }
        val detailed = defaults.copy(agendaDescriptionLines = 10, detailedPages = setOf(AgendaDisplayPage.TODAY))
        assertEquals(10, detailed.descriptionLines(AgendaDisplayPage.TODAY))
        assertEquals(0, detailed.descriptionLines(AgendaDisplayPage.CALENDAR))
        assertEquals(0, detailed.descriptionLines(AgendaDisplayPage.OVERVIEW))
        assertEquals(2, detailed.boardDescriptionLines)
    }

    @Test fun `limits stay within supported bounds`() {
        assertEquals(1, normalizeDescriptionLines(Int.MIN_VALUE))
        assertEquals(10, normalizeDescriptionLines(Int.MAX_VALUE))
        (1..10).forEach { assertEquals(it, normalizeDescriptionLines(it)) }
    }
}
