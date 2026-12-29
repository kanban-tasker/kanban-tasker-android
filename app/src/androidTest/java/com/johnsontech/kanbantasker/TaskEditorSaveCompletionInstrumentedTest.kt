package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import com.johnsontech.kanbantasker.feature.boards.TaskAttachmentWindowState
import com.johnsontech.kanbantasker.feature.boards.TaskEditorAction
import com.johnsontech.kanbantasker.feature.boards.TaskEditorScreen
import com.johnsontech.kanbantasker.feature.boards.TaskEditorUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TaskEditorSaveCompletionInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun emptyAttachmentCatalogDoesNotDispatchViewportActions() {
        val actions = mutableListOf<TaskEditorAction>()
        val state = mutableStateOf(TaskEditorUiState(taskId = 73))
        compose.setContent {
            MaterialTheme {
                TaskEditorScreen(state.value, onBack = {}, onAction = actions::add)
            }
        }
        compose.waitForIdle()
        assertEquals(emptyList<TaskEditorAction>(), actions)

        compose.runOnIdle {
            state.value =
                state.value.copy(
                    attachmentCatalog = TaskAttachmentWindowState(identity = 9, loaded = true, totalCount = 0),
                )
        }
        compose.waitForIdle()
        assertEquals(emptyList<TaskEditorAction>(), actions)
    }

    @Test
    fun createdTaskSaveDispatchesHandledAndNavigatesBackExactlyOnce() {
        val actions = mutableListOf<TaskEditorAction>()
        var backInvocations = 0

        compose.setContent {
            MaterialTheme {
                TaskEditorScreen(
                    state = TaskEditorUiState(taskId = 73, saved = true),
                    onBack = { backInvocations += 1 },
                    onAction = actions::add,
                )
            }
        }

        compose.waitForIdle()

        assertEquals(listOf<TaskEditorAction>(TaskEditorAction.SavedHandled), actions)
        assertEquals(1, backInvocations)
    }
}
