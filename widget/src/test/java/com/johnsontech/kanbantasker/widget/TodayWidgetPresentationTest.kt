package com.johnsontech.kanbantasker.widget

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.QualifiedTaskIdentity
import com.johnsontech.kanbantasker.core.model.WidgetTaskSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class TodayWidgetPresentationTest {
    @Test
    fun `signed-out presentation contains no cached counts and cannot refresh`() {
        val presentation = WidgetState.SignedOut.toPresentation()

        assertEquals(listOf("Sign in to see today's summary."), presentation.summaryLines)
        assertFalse(presentation.summaryLines.any(::containsTaskCount))
        assertEquals("Sign in", presentation.openLabel)
        assertNull(presentation.refreshLabel)
    }

    @Test
    fun `unavailable presentation contains no cached counts and offers revalidation`() {
        val presentation = WidgetState.Unavailable.toPresentation()

        assertEquals(listOf("Cloud access must be revalidated."), presentation.summaryLines)
        assertFalse(presentation.summaryLines.any(::containsTaskCount))
        assertEquals("Open app", presentation.openLabel)
        assertEquals("Retry", presentation.refreshLabel)
    }

    @Test
    fun `available presentation exposes current counts and Today actions`() {
        val presentation = WidgetState.Available(dueToday = 3, overdue = 1).toPresentation()

        assertEquals(listOf("3 due today \u00B7 1 overdue"), presentation.summaryLines)
        assertEquals("Open Today", presentation.openLabel)
        assertEquals("Refresh", presentation.refreshLabel)
    }

    @Test
    fun `small and large text widgets keep summary without overflowing task rows`() {
        assertEquals(TodayWidgetSize.COMPACT, todayWidgetSize(173f, 1f))
        assertEquals(TodayWidgetSize.SMALL, todayWidgetSize(220f, 1f))
        assertEquals(TodayWidgetSize.MEDIUM, todayWidgetSize(300f, 1f))
        assertEquals(TodayWidgetSize.LARGE, todayWidgetSize(450f, 1f))
        assertEquals(TodayWidgetSize.COMPACT, todayWidgetSize(300f, 2f))
        val presentation = WidgetState.Available(5, 1, (1..5).map(::task)).toPresentation(TodayWidgetSize.COMPACT)
        assertEquals(listOf("5 due today \u00B7 1 overdue"), presentation.summaryLines)
        assertEquals(emptyList<TodayWidgetTaskPresentation>(), presentation.tasks)
        assertEquals(0, presentation.hiddenTaskCount)
        assertEquals("Open Today", presentation.openLabel)
    }

    @Test
    fun `size variants expose one two or five tasks and report hidden rows`() {
        val state = WidgetState.Available(5, 1, (1..5).map(::task))

        assertEquals(1, state.toPresentation(TodayWidgetSize.SMALL).tasks.size)
        assertEquals(4, state.toPresentation(TodayWidgetSize.SMALL).hiddenTaskCount)
        assertEquals(2, state.toPresentation(TodayWidgetSize.MEDIUM).tasks.size)
        assertEquals(3, state.toPresentation(TodayWidgetSize.MEDIUM).hiddenTaskCount)
        assertEquals(5, state.toPresentation(TodayWidgetSize.LARGE).tasks.size)
        assertEquals(0, state.toPresentation(TodayWidgetSize.LARGE).hiddenTaskCount)
    }

    @Test
    fun `UTC midnight due date keeps its calendar day in a negative offset zone`() {
        val presentation =
            WidgetState
                .Available(
                    dueToday = 1,
                    overdue = 0,
                    tasks =
                        listOf(
                            task(1).copy(
                                dueAt = InstantValue(Instant.parse("2026-08-03T00:00:00Z")),
                            ),
                        ),
                ).toPresentation(TodayWidgetSize.SMALL, ZoneId.of("America/Los_Angeles"))

        assertEquals("Aug 3 \u00B7 High \u00B7 1/2 checklist", presentation.tasks.single().detail)
    }

    private fun task(id: Int) =
        WidgetTaskSummary(
            identity = QualifiedTaskIdentity(2, 3, id),
            title = "Task $id",
            dueAt = null,
            priority = Priority.HIGH,
            completedChecklistCount = 1,
            checklistCount = 2,
        )

    private fun containsTaskCount(line: String): Boolean = line.any(Char::isDigit)
}
