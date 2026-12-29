package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoSnapshot
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoStatus
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoTask
import com.johnsontech.kanbantasker.feature.integrations.MicrosoftTodoActions
import com.johnsontech.kanbantasker.feature.integrations.MicrosoftTodoImportDestinationAction
import com.johnsontech.kanbantasker.feature.integrations.MicrosoftTodoScreen
import com.johnsontech.kanbantasker.feature.integrations.MicrosoftTodoTaskKey
import com.johnsontech.kanbantasker.feature.integrations.MicrosoftTodoUiState
import org.junit.Rule
import org.junit.Test

class MicrosoftTodoRedesignInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun browsingScreenIsCompactAndNormalTaskHasOneCheckbox() {
        compose.setContent {
            MaterialTheme {
                MicrosoftTodoScreen(connectedState(), actions(), onBack = {})
            }
        }

        compose.onNodeWithText("Microsoft To Do (Beta)").assertIsDisplayed()
        compose.onAllNodesWithText("Import destination").assertCountEquals(0)
        compose.onAllNodes(isToggleable()).assertCountEquals(1)
        compose.onNodeWithContentDescription("Select tasks for import").assertIsDisplayed()
    }

    @Test
    fun selectionModeKeepsCheckboxMeaningSingular() {
        compose.setContent {
            MaterialTheme {
                MicrosoftTodoScreen(
                    connectedState().copy(
                        selectionMode = true,
                        selected = setOf(MicrosoftTodoTaskKey("list", "task")),
                    ),
                    actions(),
                    onBack = {},
                )
            }
        }

        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onAllNodes(isToggleable()).assertCountEquals(1)
        compose.onNodeWithContentDescription("Import selected tasks").assertIsDisplayed()
    }

    private fun connectedState() =
        MicrosoftTodoUiState(
            status =
                MicrosoftTodoStatus(
                    isAvailable = true,
                    requiresMicrosoftSignIn = false,
                    isConnected = true,
                    accountName = "person@example.com",
                ),
            snapshot =
                MicrosoftTodoSnapshot(
                    accountName = "person@example.com",
                    lists = emptyList(),
                    tasks =
                        listOf(
                            MicrosoftTodoTask(
                                externalListId = "list",
                                externalListName = "Groceries",
                                externalTaskId = "task",
                                title = "Bananas",
                            ),
                        ),
                ),
            loading = false,
        )

    private fun actions() =
        MicrosoftTodoActions(
            refreshStatus = {},
            connect = {},
            disconnect = {},
            refreshTasks = {},
            toggleSelection = { _, _ -> },
            setCompletion = { _, _, _ -> },
            importDestination = { _: MicrosoftTodoImportDestinationAction -> },
            requestSingleImport = { _, _ -> },
            requestSelectedImport = {},
            confirmImport = {},
            dismissImportSheet = {},
        )
}
