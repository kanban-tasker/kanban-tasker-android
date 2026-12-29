package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SchedulerStickyHeadersInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun dayHeadingRemainsVisibleWhenScrollingToEveningAtLargeText() {
        val date = LocalDate.of(2026, 11, 14)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    Box(Modifier.width(360.dp)) {
                        ScheduleTimeline(SchedulerUiState(mode = SchedulerMode.DAY, selectedDate = date), {}, {})
                    }
                }
            }
        }
        val header = compose.onNodeWithTag("scheduler-day-heading-$date")
        header.assertIsDisplayed()
        val top = header.fetchSemanticsNode().boundsInRoot.top
        scrollToEvening()
        compose.onNodeWithTag("scheduler-slot-$date-1140").assertIsDisplayed()
        header.assertIsDisplayed()
        assertEquals(top, header.fetchSemanticsNode().boundsInRoot.top, 1f)
        val hour = compose.onNodeWithText("7:00 PM")
        hour.assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        hour.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        val layout = layouts.single()
        assertEquals(
            "hour size=${layout.size}, right=${layout.getLineRight(
                0,
            )}, widthOverflow=${layout.didOverflowWidth}, heightOverflow=${layout.didOverflowHeight}",
            false,
            layout.hasVisualOverflow,
        )
    }

    @Test
    fun weekHorizontalScrollKeepsTheTimeGutterAndMatchingDayHeading() {
        val date = LocalDate.of(2026, 11, 14)
        val state =
            SchedulerUiState(
                mode = SchedulerMode.WEEK,
                selectedDate = date,
                selectedWorkspaceId = 3,
                filters = SchedulerFilters(boardId = 8),
                zoneId = ZoneId.of("UTC"),
            )
        val last = SchedulerPresentationPolicy.visibleDates(state.mode, date, CalendarPresentationPolicy.firstDayOfWeek()).last()
        var created: SchedulerSlotTarget? = null
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) { ScheduleTimeline(state, {}, { created = it }) }
            }
        }
        scrollToEvening()
        compose
            .onNodeWithTag("scheduler-slot-$last-1320")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithTag("scheduler-day-heading-$last").assertIsDisplayed()
        compose.onNodeWithText("10:00 PM").assertIsDisplayed()
        compose.runOnIdle { assertEquals(SchedulerPresentationPolicy.slotTarget(state, last, 1320, state.zoneId), created) }
    }

    private fun scrollToEvening() {
        // Scroll the vertical container explicitly: performScrollTo on a slot only
        // targets its nearest (horizontal) scroll parent on narrow layouts.
        compose.onNodeWithTag("scheduler-time-scroll").performSemanticsAction(SemanticsActions.ScrollBy) {
            it(0f, with(compose.density) { (12 * 64).dp.toPx() })
        }
    }
}
