package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.ScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleAgenda
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrenceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ScheduleTimedCardInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun shortBlockKeepsOneCompleteTitleLine() = checkCard(1f, 30, false)

    @Test
    fun shortBlockKeepsCompleteTitleAtLargeText() = checkCard(1.5f, 30, false)

    @Test
    fun shortBlockGrowsEnoughForOneLineAtDoubleText() = checkCard(2f, 30, false)

    @Test
    fun hourBlockKeepsCompleteTitleAndTime() = checkCard(1f, 60, true)

    private fun checkCard(
        fontScale: Float,
        minutes: Long,
        showsTime: Boolean,
    ) {
        val start = Instant.parse("2026-11-14T09:00:00Z")
        val occurrence =
            ScheduleOccurrence(
                id = "short",
                taskId = 12,
                boardId = 8,
                workspaceId = 3,
                title = "A deliberately long appointment title that cannot fit on one line",
                kind = ScheduleOccurrenceKind.WORK_BLOCK,
                startsAt = InstantValue(start),
                endsAt = InstantValue(start.plusSeconds(minutes * 60)),
            )
        val state =
            SchedulerUiState(
                mode = SchedulerMode.DAY,
                selectedDate = LocalDate.of(2026, 11, 14),
                zoneId = ZoneId.of("UTC"),
                agenda = ScheduleAgenda(occurrence.startsAt, occurrence.endsAt, listOf(occurrence)),
            )
        var opened: AgendaTaskTarget? = null
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MaterialTheme {
                    ScheduleTimeline(state, { opened = it }, {}, ScrollState(0))
                }
            }
        }
        val card = compose.onNodeWithTag("scheduler-occurrence-short")
        card.performScrollTo().assertIsDisplayed()
        val time = if (minutes == 30L) "9:00 AM–9:30 AM" else "9:00 AM–10:00 AM"
        assertTrue(card.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].any { it.contains(time) })
        assertCompleteLines(occurrence.title)
        if (showsTime) {
            assertCompleteLines(time)
        } else {
            compose.onNodeWithText(time, useUnmergedTree = true).assertDoesNotExist()
        }
        card.performClick()
        compose.runOnIdle { assertEquals(AgendaTaskTarget(3, 8, 12), opened) }
    }

    private fun assertCompleteLines(text: String) {
        val node = compose.onNodeWithText(text, useUnmergedTree = true)
        node.assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        val visibleHeight = node.fetchSemanticsNode().boundsInRoot.height
        val bottom = layout.getLineBottom(layout.lineCount - 1)
        assertTrue("Text bottom $bottom must fit visible height $visibleHeight; layout size ${layout.size}", bottom <= visibleHeight + 1f)
    }
}
