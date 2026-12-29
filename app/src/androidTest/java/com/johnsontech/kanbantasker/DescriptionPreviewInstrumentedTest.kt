package com.johnsontech.kanbantasker

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.data.LocalTaskDisplayPreferences
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.ui.AgendaDisplayScope
import com.johnsontech.kanbantasker.core.ui.DescriptionPreviewSettings
import com.johnsontech.kanbantasker.core.ui.TaskCardContextVariant
import com.johnsontech.kanbantasker.core.ui.TaskDisplayPreferencesHost
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardOptions
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DescriptionPreviewInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsPersistAndApplyToOnlyTheSelectedAgendaPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val environment = EnvironmentConfig("description_test", "", "", "test", "test", false)
        val preferences = LocalTaskDisplayPreferences(context, environment)
        preferences.setDescriptionLines(true, 2)
        preferences.setDescriptionLines(false, 4)
        AgendaDisplayPage.entries.forEach { preferences.setDetailed(it, false) }
        var opens = 0
        compose.setContent {
            MaterialTheme {
                TaskDisplayPreferencesHost(preferences) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        DescriptionPreviewSettings()
                        AgendaDisplayScope(AgendaDisplayPage.TODAY) {
                            TaskSummaryCard(
                                KanbanTask(
                                    1,
                                    1,
                                    "Preview task",
                                    description = "Description stays available in Detailed",
                                    category = "Open",
                                ),
                                TaskSummaryCardActions(open = { opens++ }),
                                options = TaskSummaryCardOptions(variant = TaskCardContextVariant.AGENDA),
                            )
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Description stays available in Detailed", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Increase detailed agenda lines").performScrollTo().performClick()
        compose.runOnIdle { preferences.setDetailed(AgendaDisplayPage.TODAY, true) }
        compose.onNodeWithText("Description stays available in Detailed", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Preview task", useUnmergedTree = true).performClick()
        compose.runOnIdle {
            assertEquals(1, opens)
            val restored = LocalTaskDisplayPreferences(context, environment).preferences.value
            assertEquals(5, restored.agendaDescriptionLines)
            assertEquals(2, restored.boardDescriptionLines)
            assertEquals(setOf(AgendaDisplayPage.TODAY), restored.detailedPages)
            preferences.setBoardDetailed(false)
            assertEquals(false, LocalTaskDisplayPreferences(context, environment).preferences.value.boardDetailed)
            assertEquals(setOf(AgendaDisplayPage.TODAY), preferences.preferences.value.detailedPages)
            preferences.setBoardDetailed(true)
            preferences.setDescriptionLines(false, 99)
            assertEquals(10, preferences.preferences.value.agendaDescriptionLines)
            preferences.setDetailed(AgendaDisplayPage.TODAY, false)
        }
        compose.onNodeWithText("Description stays available in Detailed", useUnmergedTree = true).assertDoesNotExist()
    }
}
