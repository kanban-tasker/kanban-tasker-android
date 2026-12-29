package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TaskEditorScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun compactEditorKeepsActionsVisibleAndUsesTypedColumnSelection() {
        val actions = mutableListOf<TaskEditorAction>()
        val state =
            mutableStateOf(
                TaskEditorUiState(
                    boardId = 3,
                    boardOptions = listOf(TaskBoardOption(3, "Delivery")),
                    columnOptions = listOf(TaskColumnOption(1, "Open"), TaskColumnOption(2, "Doing")),
                    category = "Open",
                    title = "Task",
                    catalogs =
                        TaskEditorCatalogState(
                            columns =
                                TaskEditorColumnWindowState(
                                    items = listOf(KanbanColumn(1, 3, "Open", 0), KanbanColumn(2, 3, "Doing", 1)),
                                    generation = 7,
                                    publication = 9,
                                    loaded = true,
                                    totalCount = 2,
                                ),
                        ),
                ),
            )

        compose.setContent {
            MaterialTheme {
                TaskEditorScreen(
                    state = state.value,
                    onBack = {},
                    onAction = {
                        actions.add(it)
                        val catalog = (it as? TaskEditorAction.Catalog)?.action
                        if (catalog is TaskEditorCatalogAction.Open) {
                            state.value =
                                state.value.copy(catalogs = state.value.catalogs.copy(sheet = catalog.sheet))
                        }
                    },
                    modifier = Modifier.width(390.dp).height(800.dp),
                )
            }
        }

        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Save task").assertIsDisplayed()
        compose.onNodeWithText("Open").performClick()
        compose.onNodeWithText("Doing").performClick()

        assertEquals(
            TaskEditorAction.Catalog(TaskEditorCatalogAction.Pick(2, 7, 9)),
            actions.last(),
        )
    }

    @Test
    fun exitConfirmationOffersKeepEditingAndDiscard() {
        compose.setContent {
            MaterialTheme {
                TaskEditorScreen(
                    state = TaskEditorUiState(exitConfirmationVisible = true),
                    onBack = {},
                    onAction = {},
                )
            }
        }

        compose.onNodeWithText("Discard your changes?").assertIsDisplayed()
        compose.onNodeWithText("Keep editing").assertIsDisplayed()
        compose.onNodeWithText("Discard changes").assertIsDisplayed()
    }

    @Test
    fun catalogControlKeepsLeadingAlignmentAndTouchTargetAtLargeText() {
        var opens = 0
        val boardName = "Release planning across the whole product workspace"
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 2f)) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    androidx.compose.foundation.layout.Box(Modifier.width(320.dp)) {
                        EditorCatalogButton("Board", boardName, enabled = true) { opens += 1 }
                    }
                }
            }
        }

        compose
            .onNode(hasText(boardName) and hasClickAction())
            .assertHeightIsAtLeast(56.dp)
            .assertWidthIsEqualTo(320.dp)
            .performClick()
        val label = compose.onNodeWithText("Board", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val selected = compose.onNodeWithText(boardName, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(label.left, selected.left)
        assertEquals(1, opens)
    }

    @Test
    fun styledCatalogControlRetainsDisabledState() {
        compose.setContent {
            MaterialTheme {
                EditorCatalogButton("Column", "Open", enabled = false) { error("Disabled choice must not open") }
            }
        }

        compose.onNode(hasText("Open") and hasClickAction()).assertIsNotEnabled()
    }
}
