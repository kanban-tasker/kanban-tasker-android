package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.CalendarAgenda
import com.johnsontech.kanbantasker.core.model.CalendarPageQuery
import com.johnsontech.kanbantasker.core.model.CalendarPageSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class CalendarMonthSchedulerInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun retainedRealRowKeepsItsOffsetWhenTheWindowEvictsEarlierRows() {
        val date = LocalDate.of(2026, 8, 3)
        var rows by mutableStateOf((1..300).map { task(it, date) })
        compose.setContent {
            val page = CollectionPage(rows, "next", "v1", 1000)
            MaterialTheme {
                MonthScheduler(
                    CalendarUiState(
                        calendarOwner = CollectionOwner("fixture", 1, 1, 1),
                        agenda = CalendarAgenda(rows),
                        workspaceId = 3,
                        selectedDate = date,
                        month = YearMonth.from(date),
                        loading = false,
                        pagedContent =
                            CalendarPagedContent(
                                CalendarPageQuery(3, date.minusDays(3), date.plusDays(35), ZoneId.systemDefault()),
                                CalendarPageSummary(mapOf(date to 1000), "v1"),
                                date,
                                page,
                                hasEarlier = rows.first().id > 1,
                            ),
                    ),
                    onSelect = {},
                    onOpenTask = {},
                )
            }
        }
        compose.onNodeWithTag("calendar-selected-day-list").performScrollToNode(hasTestTag("calendar-selected-task-250"))
        val before =
            compose
                .onNodeWithTag("calendar-selected-task-250")
                .fetchSemanticsNode()
                .boundsInRoot.top
        compose.runOnIdle { rows = (101..400).map { task(it, date) } }
        compose.waitForIdle()
        val after =
            compose
                .onNodeWithTag("calendar-selected-task-250")
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertEquals(before, after, 1f)
        compose.onNodeWithTag("calendar-selected-task-250").assertIsDisplayed()
    }

    @Test
    fun selectingMonthCellMovesHighlightAndSelectedDayAgenda() {
        val firstDate = LocalDate.of(2026, 8, 3)
        val secondDate = LocalDate.of(2026, 8, 4)
        var selectedDate by mutableStateOf(firstDate)
        var openedTask: AgendaTaskTarget? = null

        compose.setContent {
            MaterialTheme {
                MonthScheduler(
                    state =
                        CalendarUiState(
                            agenda = CalendarAgenda(listOf(task(1, firstDate), task(2, secondDate))),
                            month = YearMonth.of(2026, 8),
                            selectedDate = selectedDate,
                            workspaceId = 3,
                            loading = false,
                        ),
                    onSelect = { selectedDate = it },
                    onOpenTask = { openedTask = it },
                )
            }
        }

        compose.onNodeWithTag("calendar-month-day-$firstDate").assertIsSelected()
        compose.onNodeWithTag("calendar-month-count-$firstDate", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithText("Task 2").assertCountEquals(0)
        compose
            .onNodeWithTag("calendar-month-day-$secondDate")
            .assertIsNotSelected()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("calendar-month-day-$secondDate").assertIsSelected()
        compose
            .onNodeWithTag("calendar-selected-task-2")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.runOnIdle { assertEquals(AgendaTaskTarget(3, 7, 2), openedTask) }
    }

    @Test
    fun calendarAndScheduleCountsShareCenteredPlacement() {
        val date = LocalDate.of(2026, 7, 25)
        compose.setContent {
            MaterialTheme {
                Column {
                    MonthCountDayCell(
                        presentation = MonthCountDayPresentation(date, 1, true, false, false, "July 25, one task due"),
                        testTagPrefix = "calendar-month",
                        cellHeight = 72.dp,
                        onSelect = {},
                        modifier = Modifier.width(100.dp),
                    )
                    MonthCountDayCell(
                        presentation =
                            MonthCountDayPresentation(date, 3, true, false, false, "July 25, three scheduled occurrences"),
                        testTagPrefix = "schedule-month",
                        cellHeight = 72.dp,
                        onSelect = {},
                        modifier = Modifier.width(100.dp),
                    )
                }
            }
        }

        assertCountCentered("calendar-month", date)
        assertCountCentered("schedule-month", date)
    }

    private fun assertCountCentered(
        prefix: String,
        date: LocalDate,
    ) {
        val cell = compose.onNodeWithTag("$prefix-day-$date").fetchSemanticsNode().boundsInRoot
        val count = compose.onNodeWithTag("$prefix-count-$date", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("$prefix count should be horizontally centered", kotlin.math.abs(cell.center.x - count.center.x) <= 2f)
    }

    private fun task(
        id: Int,
        date: LocalDate,
    ) = KanbanTask(
        id = id,
        boardId = 7,
        title = "Task $id",
        category = "Doing",
        dueAt = InstantValue(Instant.parse("${date}T12:00:00Z")),
    )
}
