package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrenceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class ScheduleAllDayLaneInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun allDayCountOpensEveryItemAndDismissesBeforeOpeningTheChosenTask() {
        var opened: AgendaTaskTarget? = null
        val date = LocalDate.of(2026, 11, 14)
        val time = InstantValue(Instant.parse("2026-11-14T00:00:00Z"))
        val occurrences =
            (1..20).map { id ->
                ScheduleOccurrence(
                    id = "all-day-$id",
                    taskId = id,
                    boardId = 8,
                    workspaceId = 3,
                    title = "All-day fixture $id",
                    kind = ScheduleOccurrenceKind.DUE,
                    startsAt = time,
                    endsAt = time,
                )
            }
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(300.dp)) {
                    ScheduleAllDayLane(date, occurrences, { opened = it }, 76.dp)
                }
            }
        }
        val count = compose.onNodeWithTag("scheduler-all-day-$date")
        count.performClick()
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle { assertNull(opened) }
        count.performClick()
        compose.onNodeWithTag("scheduler-all-day-list").performScrollToNode(hasText("All-day fixture 20"))
        compose
            .onNodeWithText("All-day fixture 20")
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithText("Close").assertDoesNotExist()
        compose.runOnIdle { assertEquals(AgendaTaskTarget(3, 8, 20), opened) }
    }
}
