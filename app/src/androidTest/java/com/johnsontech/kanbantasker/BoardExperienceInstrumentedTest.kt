package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardSnapshot
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceActions
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState
import com.johnsontech.kanbantasker.feature.boards.BoardColumnActions
import com.johnsontech.kanbantasker.feature.boards.BoardContentActions
import com.johnsontech.kanbantasker.feature.boards.BoardEditorState
import com.johnsontech.kanbantasker.feature.boards.BoardNavigationActions
import com.johnsontech.kanbantasker.feature.boards.BoardTaskSort
import com.johnsontech.kanbantasker.feature.boards.BoardUiState
import com.johnsontech.kanbantasker.feature.boards.BoardsActions
import com.johnsontech.kanbantasker.feature.boards.BoardsNavigationActions
import com.johnsontech.kanbantasker.feature.boards.BoardsScreen
import com.johnsontech.kanbantasker.feature.boards.BoardsUiState
import com.johnsontech.kanbantasker.feature.boards.ColumnManagerUiState
import com.johnsontech.kanbantasker.feature.boards.ColumnManagerWindowState
import com.johnsontech.kanbantasker.feature.boards.KanbanBoardScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BoardExperienceInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun boardOverflowKeepsEditIndependentFromOpeningTheBoard() {
        var opened = 0
        var edited: Int? = null
        compose.setContent {
            MaterialTheme {
                BoardsScreen(
                    state = BoardsUiState(workspaceId = 1, boards = listOf(Board(4, name = "Roadmap")), loading = false),
                    navigation = BoardsNavigationActions({ _, _ -> opened++ }, {}),
                    actions = boardsActions().copy(openEdit = { edited = it.id }),
                )
            }
        }

        compose.onNodeWithContentDescription("Roadmap actions").performClick()
        compose.onNode(hasText("Delete") and hasAnyAncestor(isPopup())).assertIsDisplayed()
        compose.onNode(hasText("Archive") and hasAnyAncestor(isPopup())).assertDoesNotExist()
        compose.onNode(hasText("Edit") and hasAnyAncestor(isPopup())).assertIsDisplayed().performClick()

        assertEquals(0, opened)
        assertEquals(4, edited)
        compose.onAllNodes(isPopup()).assertCountEquals(0)
    }

    @Test fun workspacePickerExposesSearchAndSingleScrollContinuation() {
        var query = ""
        var loads = 0
        var selected = 0
        compose.setContent {
            MaterialTheme {
                BoardsScreen(
                    state =
                        BoardsUiState(
                            workspaceId = 1,
                            workspaces = listOf(Workspace(1, "Current")),
                            loading = false,
                            workspaceChoices =
                                WorkspaceChoiceState(
                                    items = listOf(Workspace(800, "Outside initial catalog")),
                                    totalCount = 300,
                                    hasMore = true,
                                    collectionVersion = "fixture-v1",
                                ),
                        ),
                    navigation = BoardsNavigationActions({ _, _ -> }, {}),
                    actions =
                        boardsActions().copy(
                            selectWorkspace = { selected = it },
                            workspaceChoices = WorkspaceChoiceActions(search = { query = it }, loadMore = { loads++ }),
                        ),
                )
            }
        }
        compose.onNodeWithContentDescription("Change workspace").performClick()
        compose.onNodeWithText("Outside initial catalog").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, loads) }
        compose.onNodeWithText("Search workspaces").performTextInput("elsewhere")
        compose.runOnIdle { assertEquals("elsewhere", query) }
        compose.runOnIdle { assertEquals(1, loads) }
        compose.onNodeWithText("Outside initial catalog").performClick()
        compose.runOnIdle { assertEquals(800, selected) }
    }

    @Test
    fun taggedTaskAndColumnManagerAreDiscoverable() {
        val column = KanbanColumn(1, 4, "Open", 0)
        val task = KanbanTask(9, 4, "Prepare release", category = "Open", tags = "Customer")
        val snapshot =
            BoardSnapshot(
                board = Board(4, name = "Roadmap"),
                columns = listOf(column),
                tasks = listOf(task),
                tags = listOf(TaskTag(2, name = "Customer", colorHex = "#336699")),
            )
        val boardState =
            mutableStateOf(
                BoardUiState(
                    workspaceId = 3,
                    boardId = 4,
                    read = fixtureBoardRead(snapshot.board, snapshot.columns, snapshot.tasks),
                    tagCatalog = snapshot.tags,
                ),
            )
        compose.setContent {
            MaterialTheme {
                KanbanBoardScreen(
                    state = boardState.value,
                    navigation = boardNavigation(),
                    contentActions = boardContentActions(),
                    columnActions =
                        boardColumnActions {
                            val order =
                                boardState.value.read.headers.items
                                    .map { it.column.id }
                            boardState.value =
                                boardState.value.copy(
                                    columnsVisible = true,
                                    columnManager = ColumnManagerUiState(order, order),
                                    columnCatalog = ColumnManagerWindowState(active = true, headers = boardState.value.read.headers),
                                )
                        },
                )
            }
        }

        compose.onNodeWithText("Customer").assertIsDisplayed()
        compose.onAllNodesWithText("Add column").assertCountEquals(0)
        compose.onNodeWithContentDescription("Manage columns").performClick()
        compose.onNodeWithText("Add column").assertIsDisplayed()
    }

    @Test
    fun boardLimitKeepsEditorAndOffersPlans() {
        var planInvocations = 0
        val editor =
            BoardEditorState.create().copy(
                name = "Second board",
                error = AppError.FeatureDenied("Your plan includes one board.", "max_boards", "limited"),
            )
        compose.setContent {
            MaterialTheme {
                BoardsScreen(
                    state =
                        BoardsUiState(
                            workspaceId = 1,
                            workspaces = listOf(Workspace(1, "My Workspace")),
                            boards = listOf(Board(1, name = "Existing")),
                            loading = false,
                            editor = editor,
                        ),
                    navigation = BoardsNavigationActions({ _, _ -> }, { planInvocations += 1 }),
                    actions = boardsActions(),
                )
            }
        }

        compose.onNodeWithText("Second board").assertIsDisplayed()
        compose.onNodeWithText("View plans").assertIsDisplayed().performClick()

        assertEquals(1, planInvocations)
    }

    @Test
    fun filterLabelsExposeAndChangeTheirAccessibleSelectionState() {
        val state =
            mutableStateOf(
                BoardUiState(
                    workspaceId = 3,
                    boardId = 4,
                    read = fixtureBoardRead(Board(4, name = "Roadmap"), listOf(KanbanColumn(1, 4, "Open", 0)), emptyList()),
                ),
            )
        compose.setContent {
            MaterialTheme {
                KanbanBoardScreen(
                    state = state.value,
                    navigation = boardNavigation(),
                    contentActions =
                        boardContentActions().copy(
                            sort = { state.value = state.value.copy(sort = it) },
                            toggleArchived = { state.value = state.value.copy(showArchived = !state.value.showArchived) },
                        ),
                    columnActions = boardColumnActions {},
                )
            }
        }
        compose.onNodeWithContentDescription("Filter and sort").performClick()
        compose
            .onNodeWithText("Title")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
            .assertIsSelected()
        compose
            .onNodeWithText("Priority")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
            .assertIsSelected()
        compose
            .onNodeWithText("Include archived tasks")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
            .assertIsOn()
        compose.runOnIdle {
            assertEquals(BoardTaskSort.PRIORITY, state.value.sort)
            assertEquals(true, state.value.showArchived)
        }
    }

    private fun boardNavigation() = BoardNavigationActions({}, {}, {}, {}, {})

    private fun boardContentActions() =
        BoardContentActions(
            refresh = {},
            search = {},
            toggleArchived = {},
            sort = {},
            selectColumn = {},
            toggleColumn = {},
            moveTask = {},
            showTaskReorder = {},
            hideTaskReorder = {},
            dismissTaskOrderDiscard = {},
            discardTaskOrder = {},
            moveTaskInDraft = { _, _ -> },
            saveTaskOrder = {},
            clearError = {},
        )

    private fun boardColumnActions(showManager: () -> Unit) =
        BoardColumnActions(
            showManager = showManager,
            hideManager = {},
            create = {},
            edit = {},
            dismissEditor = {},
            updateName = {},
            updateWipLimit = {},
            updateCompleted = {},
            updateArchive = {},
            save = {},
            delete = {},
            move = { _, _ -> },
            saveOrder = {},
            dismissOrderDiscard = {},
            discardOrder = {},
        )

    private fun boardsActions() = BoardsActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
}
