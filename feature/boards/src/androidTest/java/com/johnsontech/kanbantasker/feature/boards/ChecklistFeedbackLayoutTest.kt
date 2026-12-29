package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.ui.InlineChecklistContent
import com.johnsontech.kanbantasker.core.ui.InlineChecklistKey
import com.johnsontech.kanbantasker.core.ui.InlineChecklistState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChecklistFeedbackLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pendingWriteDoesNotInsertUncertaintyAboveEditorContent() {
        val state = mutableStateOf(TaskEditorUiState(title = "Pending checklist layout"))
        val warning =
            "The last checklist or comment change could not be confirmed. Review the server state before starting another change."
        compose.setContent { MaterialTheme { TaskEditorScreen(state.value, {}, {}) } }
        val before = compose.onNodeWithText(state.value.title).fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { state.value = state.value.copy(auxiliaryBusy = true, childWriteUncertain = true) }
        compose.onNodeWithText(warning).assertDoesNotExist()
        assertEquals(before, compose.onNodeWithText(state.value.title).fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { state.value = state.value.copy(auxiliaryBusy = false, childWriteUncertain = false) }
        assertEquals(before, compose.onNodeWithText(state.value.title).fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { state.value = state.value.copy(childWriteUncertain = true) }
        compose.onNodeWithText(warning).assertExists()
    }

    @Test fun inlineRefreshKeepsCheckedRowAndCardGeometry() {
        val step = TaskStep(1, 9, "Checklist acceptance", false, 0)
        val state = mutableStateOf(InlineChecklistState(listOf(step), 1, 0, loading = false))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(300.dp).testTag("checklist")) {
                    InlineChecklistContent(state.value, InlineChecklistKey(1, 2, 9), {}, {})
                }
            }
        }
        val before = compose.onNodeWithTag("checklist").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            state.value = state.value.copy(steps = listOf(step.copy(isComplete = true)), completed = 1, saving = true)
        }
        compose.onNode(isToggleable()).assertIsOn()
        compose.runOnIdle { state.value = state.value.copy(saving = false, loading = true) }
        compose.onNodeWithText("Loading checklist…").assertDoesNotExist()
        compose.onNode(isToggleable()).assertIsOn()
        val refreshing = compose.onNodeWithTag("checklist").fetchSemanticsNode().boundsInRoot
        assertEquals(before, refreshing)
        compose.runOnIdle { state.value = state.value.copy(loading = false) }
        assertEquals(before, compose.onNodeWithTag("checklist").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun editorRefreshKeepsRowsAtTheSamePosition() {
        val step = TaskStep(1, 9, "Editor checklist acceptance", true, 0)
        val state =
            mutableStateOf(
                TaskEditorUiState(
                    task = KanbanTask(9, 2, "Task", category = "Backlog"),
                    checklistCatalog =
                        TaskEditorChecklistWindowState(
                            items = listOf(step),
                            totalCount = 1,
                            completedCount = 1,
                            loaded = true,
                        ),
                ),
            )
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(300.dp).testTag("checklist")) { ChecklistSection(state.value) {} }
            }
        }
        val before = compose.onNodeWithText(step.title).fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { state.value = state.value.copy(checklistCatalog = state.value.checklistCatalog.copy(loading = true)) }
        compose.onNodeWithText("Loading checklist…").assertDoesNotExist()
        assertEquals(before, compose.onNodeWithText(step.title).fetchSemanticsNode().boundsInRoot)
    }
}
