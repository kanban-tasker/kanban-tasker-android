package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleAgenda
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrenceKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

class SchedulerDstSlotInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun detroitMarkersAcrossRollback() = checkRollbackMarkers("America/Detroit", "2026-11-01T05:45:00Z", 105, 60)

    @Test
    fun berlinMarkersAcrossRollback() = checkRollbackMarkers("Europe/Berlin", "2026-10-25T00:45:00Z", 165, 120)

    @Test
    fun lordHoweMarkersAcrossRollback() = checkRollbackMarkers("Australia/Lord_Howe", "2026-04-04T14:45:00Z", 105, 90)

    @Test
    fun monthKeepsLateMarkersOnTheirDateAndCountsOvernightWorkOnBoth() {
        val zone = ZoneId.of("Asia/Kathmandu")
        val date = LocalDate.of(2026, 11, 12)
        val start = InstantValue(date.atTime(23, 45).atZone(zone).toInstant())
        val end = InstantValue(start.value.plusSeconds(1800))
        val due =
            ScheduleOccurrence(
                id = "due",
                taskId = 1,
                boardId = 8,
                workspaceId = 3,
                title = "Late due",
                kind = ScheduleOccurrenceKind.DUE,
                startsAt = start,
                endsAt = end,
            )
        val marker = due.copy(id = "start", taskId = 2, title = "Late start", kind = ScheduleOccurrenceKind.START)
        val work = due.copy(id = "work", taskId = 3, title = "Overnight work", kind = ScheduleOccurrenceKind.WORK_BLOCK)
        val state =
            mutableStateOf(
                SchedulerUiState(
                    selectedDate = date,
                    zoneId = zone,
                    mode = SchedulerMode.MONTH,
                    agenda = ScheduleAgenda(start, end, listOf(due, marker, work)),
                ),
            )
        compose.setContent {
            ScheduleMonth(
                state.value,
                onSelectDate = { state.value = state.value.copy(selectedDate = it) },
                onOpenTask = {},
            )
        }
        val next = date.plusDays(1)
        compose.onNodeWithTag("schedule-month-count-$date", useUnmergedTree = true).onChild().assertTextEquals("3")
        compose.onNodeWithTag("schedule-month-count-$next", useUnmergedTree = true).onChild().assertTextEquals("1")
        compose.onNodeWithTag("schedule-month-day-$next").performScrollTo().performTouchInput { click() }
        compose.onNodeWithText("1 occurrence").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("schedule-selected-work").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithTag("schedule-selected-due").assertCountEquals(0)
        compose.onAllNodesWithTag("schedule-selected-start").assertCountEquals(0)
    }

    private fun checkRollbackMarkers(
        zoneName: String,
        timestamp: String,
        minute: Int,
        rollbackMinute: Int,
    ) {
        val zone = ZoneId.of(zoneName)
        val instant = Instant.parse(timestamp)
        val date = instant.atZone(zone).toLocalDate()
        val marker =
            ScheduleOccurrence(
                id = "due",
                taskId = 1,
                boardId = 8,
                workspaceId = 3,
                title = "Due marker",
                kind = ScheduleOccurrenceKind.DUE,
                startsAt = InstantValue(instant),
                endsAt = InstantValue(instant.plusSeconds(1800)),
            )
        val work =
            marker.copy(
                id = "work",
                taskId = 2,
                kind = ScheduleOccurrenceKind.WORK_BLOCK,
                endsAt = InstantValue(instant.plusSeconds(1200)),
            )
        val state = mutableStateOf(SchedulerUiState(selectedDate = date, zoneId = zone, mode = SchedulerMode.DAY))
        val scroll = ScrollState(0)
        var opened: AgendaTaskTarget? = null
        compose.setContent { ScheduleTimeline(state.value, onOpenTask = { opened = it }, onCreateSlot = {}, verticalScroll = scroll) }
        for (kind in listOf(ScheduleOccurrenceKind.DUE, ScheduleOccurrenceKind.START)) {
            val point = marker.copy(kind = kind)
            compose.runOnIdle {
                opened = null
                state.value = state.value.copy(agenda = ScheduleAgenda(point.startsAt, point.endsAt, listOf(point, work)))
            }
            scrollTimelineToStart(scroll)
            val timeline = compose.onNodeWithTag("scheduler-timeline-$date").fetchSemanticsNode().boundsInRoot
            val hour =
                compose
                    .onNodeWithTag("scheduler-slot-$date-0")
                    .fetchSemanticsNode()
                    .boundsInRoot.height * 2

            fun expectedTop(atMinute: Int) = timeline.top + hour * atMinute / 60
            val card = compose.onNodeWithTag("scheduler-occurrence-due")
            assertEquals(expectedTop(minute), card.fetchSemanticsNode().boundsInRoot.top, 2f)
            val split =
                compose.onAllNodesWithTag("scheduler-occurrence-work").assertCountEquals(2).fetchSemanticsNodes().sortedBy {
                    it.boundsInRoot.top
                }
            assertEquals(expectedTop(rollbackMinute), split.first().boundsInRoot.top, 2f)
            assertEquals(expectedTop(minute), split.last().boundsInRoot.top, 2f)
            card.assertIsDisplayed().performTouchInput { click() }
            compose.runOnIdle { assertEquals(point.taskId, opened?.taskId) }
        }
    }

    @Test
    fun repeatedHourCardShowsSavedSlotAndOpensTheRightTask() {
        val original = TimeZone.getDefault()
        try {
            val zone = ZoneId.of("America/Detroit")
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            val date = LocalDate.of(2026, 11, 1)
            val state =
                SchedulerUiState(
                    mode = SchedulerMode.DAY,
                    selectedDate = date,
                    selectedWorkspaceId = 3,
                    filters = SchedulerFilters(boardId = 8),
                )
            val slot = requireNotNull(SchedulerPresentationPolicy.slotTarget(state, date, 90, zone))
            val task =
                ScheduleOccurrence(
                    id = "fold",
                    taskId = 12,
                    boardId = 8,
                    workspaceId = 3,
                    title = "Night shift",
                    kind = ScheduleOccurrenceKind.WORK_BLOCK,
                    startsAt = InstantValue(slot.startsAt),
                    endsAt = InstantValue(slot.endsAt),
                )
            var opened: AgendaTaskTarget? = null
            val scroll = ScrollState(0)
            compose.setContent {
                ScheduleTimeline(state.copy(agenda = ScheduleAgenda(task.startsAt, task.endsAt, listOf(task))), onOpenTask = {
                    opened = it
                }, onCreateSlot = {}, verticalScroll = scroll)
            }
            scrollTimelineToStart(scroll)
            val expected =
                java.time.format.DateTimeFormatter.ofPattern("h:mm a XXX", Locale.getDefault()).let { format ->
                    "${slot.startsAt.atZone(zone).format(format)}–${slot.endsAt.atZone(zone).format(format)}"
                }
            val descriptions =
                compose.onNodeWithTag("scheduler-occurrence-fold").fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
            assertTrue(descriptions.any { it.contains(expected) })
            compose.onNodeWithTag("scheduler-occurrence-fold").performClick()
            compose.runOnIdle { assertEquals(AgendaTaskTarget(3, 8, 12), opened) }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun monthDisablesSkippedDateAndOpensTheFollowingDaysAppointmentOnce() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Apia"))
            val date = LocalDate.of(2011, 12, 31)
            val appointment =
                ScheduleOccurrence(
                    id = "next-day",
                    taskId = 12,
                    boardId = 8,
                    workspaceId = 3,
                    title = "Following day",
                    kind = ScheduleOccurrenceKind.WORK_BLOCK,
                    startsAt = InstantValue(Instant.parse("2011-12-30T13:00:00Z")),
                    endsAt = InstantValue(Instant.parse("2011-12-30T14:00:00Z")),
                )
            val state =
                SchedulerUiState(
                    mode = SchedulerMode.MONTH,
                    selectedDate = date,
                    agenda = ScheduleAgenda(appointment.startsAt, appointment.endsAt, listOf(appointment)),
                )
            var opened: AgendaTaskTarget? = null
            compose.setContent { ScheduleMonth(state, onSelectDate = {}, onOpenTask = { opened = it }) }
            compose.onNodeWithTag("schedule-month-day-2011-12-30").assertIsNotEnabled()
            compose.onNodeWithTag("schedule-month-count-2011-12-30").assertDoesNotExist()
            compose.onNodeWithTag("schedule-month-day-2011-12-31").assertIsEnabled()
            compose.onNodeWithTag("schedule-selected-next-day").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(AgendaTaskTarget(3, 8, 12), opened) }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun changingZonesUpdatesTheSkippedCellWhileMonthStaysOpen() {
        val zone = mutableStateOf(ZoneId.of("UTC"))
        val selected = LocalDate.of(2011, 12, 31)
        compose.setContent {
            ScheduleMonth(
                SchedulerUiState(mode = SchedulerMode.MONTH, selectedDate = selected, zoneId = zone.value),
                onSelectDate = {},
                onOpenTask = {},
            )
        }
        val day = compose.onNodeWithTag("schedule-month-day-2011-12-30")
        day.assertIsEnabled()
        compose.runOnIdle { zone.value = ZoneId.of("Pacific/Apia") }
        day.assertIsNotEnabled()
        compose.runOnIdle { zone.value = ZoneId.of("UTC") }
        day.assertIsEnabled()
    }

    @Test
    fun springGapCannotOpenDraftAndNextValidSlotCreatesThirtyMinuteInterval() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Detroit"))
            val date = LocalDate.of(2026, 3, 8)
            val state =
                SchedulerUiState(
                    mode = SchedulerMode.DAY,
                    selectedDate = date,
                    selectedWorkspaceId = 3,
                    filters = SchedulerFilters(boardId = 8),
                )
            var draft: SchedulerSlotTarget? = null
            val scroll = ScrollState(0)
            compose.setContent {
                ScheduleTimeline(state, onOpenTask = {}, onCreateSlot = { draft = it }, verticalScroll = scroll)
            }
            scrollTimelineToStart(scroll)
            compose.onNodeWithTag("scheduler-slot-$date-150").assertIsDisplayed().assertIsNotEnabled()
            compose
                .onNodeWithTag("scheduler-slot-$date-180")
                .assertIsDisplayed()
                .assertIsEnabled()
                .performClick()
            compose.runOnIdle {
                assertEquals(Instant.parse("2026-03-08T07:00:00Z"), draft?.startsAt)
                assertEquals(Instant.parse("2026-03-08T07:30:00Z"), draft?.endsAt)
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun touchCoordinatesAt432DpiOpenTheRightSlotsThroughTheEndOfTheDay() {
        val date = LocalDate.of(2026, 11, 12)
        val zone = ZoneId.of("UTC")
        val state =
            SchedulerUiState(
                selectedDate = date,
                mode = SchedulerMode.DAY,
                zoneId = zone,
                selectedWorkspaceId = 3,
                filters = SchedulerFilters(boardId = 8),
            )
        val scroll = ScrollState(0)
        val drafts = mutableListOf<SchedulerSlotTarget>()
        val density = 432f / 160f
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density)) {
                ScheduleTimeline(state, onOpenTask = {}, onCreateSlot = drafts::add, verticalScroll = scroll)
            }
        }
        compose.waitForIdle()
        runBlocking { scroll.scrollTo(scroll.maxValue) }
        compose.waitForIdle()

        val timeline = compose.onNodeWithTag("scheduler-timeline-$date").fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot()
        val origin = root.fetchSemanticsNode().boundsInRoot.topLeft
        val bottom = timeline.bottom
        val boundary = bottom - 32f * density
        for (y in listOf(boundary - 3f, boundary + 3f, bottom - 3f)) {
            root.performTouchInput { click(Offset(timeline.center.x, y) - origin) }
        }
        compose.runOnIdle {
            assertEquals(
                listOf("23:00", "23:30", "23:30").map { Instant.parse("2026-11-12T$it:00Z") },
                drafts.map { it.startsAt },
            )
            drafts.forEach { assertEquals(it.startsAt.plusSeconds(1800), it.endsAt) }
        }
    }

    private fun scrollTimelineToStart(scroll: ScrollState) {
        compose.waitForIdle()
        runBlocking { scroll.scrollTo(0) }
        compose.waitForIdle()
    }
}
