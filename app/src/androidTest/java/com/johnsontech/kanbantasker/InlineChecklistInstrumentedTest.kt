package com.johnsontech.kanbantasker

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.ui.AgendaDisplayScope
import com.johnsontech.kanbantasker.core.ui.InlineChecklistAction
import com.johnsontech.kanbantasker.core.ui.InlineChecklistHost
import com.johnsontech.kanbantasker.core.ui.InlineChecklistKey
import com.johnsontech.kanbantasker.core.ui.InlineChecklistState
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences
import com.johnsontech.kanbantasker.core.ui.TaskCardContextVariant
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardOptions
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class InlineChecklistInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val key = InlineChecklistKey(1, 2, 3)
    private val step = TaskStep(4, 3, "A checklist row with a long title that wraps on a narrow phone", false, 0)

    @Test
    fun inlineCheckboxAndExpansionDoNotOpenTaskAndCompactReleasesPreview() {
        val preferences = mutableStateOf(TaskDisplayPreferences(detailedPages = setOf(AgendaDisplayPage.TODAY)))
        val state =
            mutableStateOf(InlineChecklistState(List(8) { step.copy(id = it + 4, title = "Step ${it + 1}") }, 8, 0, loading = false))
        val actions = mutableListOf<InlineChecklistAction>()
        var opens = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalTaskDisplayPreferences provides preferences.value) {
                    InlineChecklistHost(mapOf(key to state.value), { action ->
                        actions.add(action)
                        if (action is InlineChecklistAction.Expand) state.value = state.value.copy(visibleCount = 8)
                    }) {
                        AgendaDisplayScope(AgendaDisplayPage.TODAY) {
                            Column(Modifier.width(300.dp).verticalScroll(rememberScrollState())) {
                                TaskSummaryCard(
                                    task = KanbanTask(3, 2, "Open this task", category = "Backlog", workspaceId = 1, checklistCount = 8),
                                    actions = TaskSummaryCardActions(open = { opens++ }),
                                    options = TaskSummaryCardOptions(variant = TaskCardContextVariant.AGENDA),
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Step 1").performScrollTo().performClick()
        compose.onNodeWithText("Show 5 more").performScrollTo().performClick()
        compose.onNodeWithText("Step 8").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0, opens)
            assertEquals(1, actions.filterIsInstance<InlineChecklistAction.Toggle>().size)
            preferences.value = TaskDisplayPreferences()
        }
        compose.onNodeWithText("Step 1").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, actions.filterIsInstance<InlineChecklistAction.Detach>().size) }
        compose.onNodeWithText("Open this task", useUnmergedTree = true).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun uncertainChangeDisablesCheckboxAndOffersReadOnlyRefresh() {
        val actions = mutableListOf<InlineChecklistAction>()
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(300.dp).verticalScroll(rememberScrollState())) {
                    com.johnsontech.kanbantasker.core.ui.InlineChecklistContent(
                        InlineChecklistState(listOf(step), 1, 0, loading = false, error = "Could not confirm the change."),
                        key,
                        actions::add,
                        {},
                    )
                }
            }
        }
        compose.onNodeWithText(step.title).assertIsNotEnabled()
        compose.onNodeWithText("Refresh checklist").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(InlineChecklistAction.Refresh(key)), actions) }
    }
}
