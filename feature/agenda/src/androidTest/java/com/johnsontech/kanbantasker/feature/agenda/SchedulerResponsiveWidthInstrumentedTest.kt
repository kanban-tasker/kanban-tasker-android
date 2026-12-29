package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class SchedulerResponsiveWidthInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun dayGridFillsPhoneAndTabletAfterResize() {
        val width = mutableStateOf(360.dp)
        val date = LocalDate.of(2026, 11, 14)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                MaterialTheme {
                    Box(Modifier.width(width.value)) {
                        ScheduleTimeline(SchedulerUiState(mode = SchedulerMode.DAY, selectedDate = date), {}, {})
                    }
                }
            }
        }
        assertFillsViewport(date, date)
        compose.runOnIdle { width.value = 1000.dp }
        assertFillsViewport(date, date)
        compose.runOnIdle { width.value = 280.dp }
        assertFillsViewport(date, date)
    }

    @Test
    fun weekExpandsAcrossWideTabletAndSwitchesBackToFullWidthDay() {
        val date = LocalDate.of(2026, 11, 14)
        val mode = mutableStateOf(SchedulerMode.WEEK)
        compose.setContent {
            BoxWithConstraints {
                // Fit the logical tablet viewport even when CI runs on a physical phone-sized surface.
                val tabletDensity = Density(minOf(1f, constraints.maxWidth / 2040f))
                CompositionLocalProvider(LocalDensity provides tabletDensity) {
                    MaterialTheme {
                        Box(Modifier.width(2040.dp)) {
                            ScheduleTimeline(SchedulerUiState(mode = mode.value, selectedDate = date), {}, {})
                        }
                    }
                }
            }
        }
        val dates = SchedulerPresentationPolicy.visibleDates(mode.value, date, CalendarPresentationPolicy.firstDayOfWeek())
        assertFillsViewport(dates.first(), dates.last())
        compose.runOnIdle { mode.value = SchedulerMode.DAY }
        assertFillsViewport(date, date)
    }

    private fun assertFillsViewport(
        first: LocalDate,
        last: LocalDate,
    ) {
        compose.waitForIdle()
        val viewport = compose.onNodeWithTag("scheduler-grid-viewport").fetchSemanticsNode().boundsInRoot
        val firstColumn = compose.onNodeWithTag("scheduler-day-column-$first").fetchSemanticsNode().boundsInRoot
        val lastColumn = compose.onNodeWithTag("scheduler-day-column-$last").fetchSemanticsNode().boundsInRoot
        val slot = compose.onNodeWithTag("scheduler-slot-$last-480")
        slot.assertIsDisplayed()
        assertEquals(viewport.left, firstColumn.left, 1f)
        // Each day can round by at most half a physical pixel when sharing the viewport.
        assertEquals(viewport.right, lastColumn.right, 4f)
        assertEquals(lastColumn.right, slot.fetchSemanticsNode().boundsInRoot.right, 1f)
    }
}
