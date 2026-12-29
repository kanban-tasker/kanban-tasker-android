package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.InstantValue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class TaskSchedulePresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun identicalDatesRemainLabeledAndClearOnlyTheirOwnFieldAtLargeText() {
        val actions = mutableListOf<TaskEditorAction>()
        val time = InstantValue(Instant.parse("2026-11-15T17:00:00Z"))
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                MaterialTheme {
                    Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                        ScheduleSection(TaskEditorUiState(startAt = time, dueAt = time, endAt = time), actions::add)
                    }
                }
            }
        }
        listOf("Due date", "Work block start", "Work block end").forEach { label ->
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
            compose.onNodeWithContentDescription("Clear $label").performScrollTo().performClick()
        }
        assertEquals(
            listOf(TaskEditorAction.ChangeDue(null), TaskEditorAction.ChangeStart(null), TaskEditorAction.ChangeEnd(null)),
            actions,
        )
        compose.onNodeWithText("Recurrence").performScrollTo().assertIsDisplayed()
    }
}
