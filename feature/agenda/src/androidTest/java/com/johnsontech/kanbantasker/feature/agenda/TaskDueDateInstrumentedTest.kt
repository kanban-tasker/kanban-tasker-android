package com.johnsontech.kanbantasker.feature.agenda

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.ui.RichTaskCard
import com.johnsontech.kanbantasker.core.ui.TaskCardContextVariant
import com.johnsontech.kanbantasker.core.ui.TaskCardPresentationOptions
import com.johnsontech.kanbantasker.core.ui.TaskCardPresentationPolicy
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class TaskDueDateInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun allDayAndTimedMidnightCardsKeepDistinctDates() = verifyCards(1f)

    @Test
    fun largeTextKeepsAllDayDateReadable() = verifyCards(1.5f)

    private fun verifyCards(fontScale: Float) {
        val due = InstantValue(Instant.parse("2026-09-05T00:00:00Z"))
        val task = KanbanTask(1, 1, "All-day fixture", category = "Doing", dueAt = due)
        val options =
            TaskCardPresentationOptions(
                variant = TaskCardContextVariant.AGENDA,
                now = Instant.parse("2026-09-05T12:00:00Z"),
                zoneId = ZoneId.of("America/New_York"),
            )
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                KanbanTaskerTheme(dynamicColor = false) {
                    Column {
                        RichTaskCard(
                            TaskCardPresentationPolicy.present(
                                task,
                                options,
                            ),
                            actions =
                                com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions(open = {
                                }),
                        )
                        RichTaskCard(
                            TaskCardPresentationPolicy.present(task.copy(id = 2, title = "Timed fixture", startAt = due), options),
                            actions =
                                com.johnsontech.kanbantasker.core.ui
                                    .TaskSummaryCardActions(open = {}),
                        )
                    }
                }
            }
        }
        val expectedDate = DateTimeFormatter.ofPattern("MMM d").format(LocalDate.of(2026, 9, 5))
        val expectedTimed = DateTimeFormatter.ofPattern("MMM d, h:mm a").format(LocalDateTime.of(2026, 9, 4, 20, 0))
        compose.onNodeWithText("Due $expectedDate · All day", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Due $expectedTimed", useUnmergedTree = true).assertIsDisplayed()
    }
}
