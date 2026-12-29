package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.KanbanColorPickerField
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage
import com.johnsontech.kanbantasker.core.ui.TaskCardContextVariant
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardOptions
import com.johnsontech.kanbantasker.feature.agenda.TodayActions
import com.johnsontech.kanbantasker.feature.agenda.TodayFocus
import com.johnsontech.kanbantasker.feature.agenda.TodayNavigationActions
import com.johnsontech.kanbantasker.feature.agenda.TodayQuickTaskActions
import com.johnsontech.kanbantasker.feature.agenda.TodayScreen
import com.johnsontech.kanbantasker.feature.agenda.TodayUiState
import com.johnsontech.kanbantasker.feature.agenda.TodayWorkspaceActions
import com.johnsontech.kanbantasker.feature.boards.BoardColumnActions
import com.johnsontech.kanbantasker.feature.boards.BoardContentActions
import com.johnsontech.kanbantasker.feature.boards.BoardNavigationActions
import com.johnsontech.kanbantasker.feature.boards.BoardUiState
import com.johnsontech.kanbantasker.feature.boards.ColumnManagerUiState
import com.johnsontech.kanbantasker.feature.boards.KanbanBoardScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class RedesignAcceptanceInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun todayExposesWorkspaceMetricsFocusAndQuickTask() {
        var workspaceSelectorInvocations = 0
        var quickTaskInvocations = 0
        var selectedFocus: TodayFocus? = null
        val tasks = (1..4).map(::agendaTask)

        compose.setContent {
            MaterialTheme {
                TodayScreen(
                    state =
                        TodayUiState(
                            agenda =
                                TodayAgenda(
                                    dueToday = tasks.take(1),
                                    overdue = tasks.take(2),
                                    highPriority = tasks.take(3),
                                    upcoming = tasks,
                                ),
                            workspaces = listOf(Workspace(7, "Product", boardCount = 2)),
                            selectedWorkspaceId = 7,
                            loading = false,
                        ),
                    actions =
                        todayActions(
                            openWorkspaceSelector = { workspaceSelectorInvocations += 1 },
                            requestQuickTask = { quickTaskInvocations += 1 },
                            setFocus = { selectedFocus = it },
                        ),
                )
            }
        }

        compose.onNodeWithText("Product").assertIsDisplayed().performClick()
        compose.onNodeWithText("Task").assertIsDisplayed().performClick()
        compose.onAllNodesWithText("Today").assertCountEquals(2)
        compose.onNodeWithText("Overdue").assertIsDisplayed()
        compose.onNodeWithText("High priority").assertIsDisplayed()
        compose.onAllNodesWithText("Upcoming").assertCountEquals(2)
        compose.onNodeWithText("4").assertIsDisplayed()
        compose
            .onNodeWithText("High")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, workspaceSelectorInvocations)
        assertEquals(1, quickTaskInvocations)
        assertEquals(TodayFocus.HIGH, selectedFocus)
    }

    @Test
    fun richTaskCardExposesTalkBackSummaryTagsAndOverflowAction() {
        var overflowInvocations = 0
        val task =
            KanbanTask(
                id = 31,
                boardId = 4,
                title = "Prepare release",
                description = "Coordinate the release checklist",
                category = "Review",
                priority = "High",
                tags = "Customer, Release, ux, Blocked",
                dueAt = InstantValue(Instant.parse("2020-01-02T15:30:00Z")),
                steps =
                    listOf(
                        TaskStep(1, 31, "Draft notes", true, 0),
                        TaskStep(2, 31, "Notify customers", false, 1),
                    ),
                workspaceName = "Product",
                boardName = "Roadmap",
                columnName = "Review",
            )

        compose.setContent {
            MaterialTheme {
                TaskSummaryCard(
                    task = task,
                    actions =
                        TaskSummaryCardActions(
                            open = {},
                            openOverflow = { overflowInvocations += 1 },
                        ),
                    options =
                        TaskSummaryCardOptions(
                            variant = TaskCardContextVariant.AGENDA,
                            tagCatalog =
                                listOf(
                                    TaskTag(1, name = "Customer", colorHex = "#336699"),
                                    TaskTag(2, name = "Release", colorHex = "#8A2BE2"),
                                    TaskTag(3, name = "ux", colorHex = "#005F45"),
                                    TaskTag(4, name = "Blocked", colorHex = "#B3261E"),
                                ),
                        ),
                )
            }
        }

        val card = compose.onNodeWithContentDescription("Prepare release", substring = true)
        card.assertIsDisplayed()
        compose.onNodeWithContentDescription("high priority", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Overdue", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Checklist 1 of 2 complete", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Tags: Customer, Release, ux, Blocked", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Actions available", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Customer", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Release", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("ux", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("+1", useUnmergedTree = true).assertIsDisplayed()

        card
            .fetchSemanticsNode()
            .config[SemanticsActions.CustomActions]
            .single { it.label == "Open task actions" }
            .action()
        assertEquals(1, overflowInvocations)
    }

    @Test
    fun colorPickerStagesAccessiblePresetSelectionUntilDone() {
        val selectedColor = mutableStateOf("#0C66E4")
        compose.setContent {
            MaterialTheme {
                KanbanColorPickerField(
                    label = "Tag color",
                    colorHex = selectedColor.value,
                    onColorSelected = { selectedColor.value = it },
                )
            }
        }

        compose.onNodeWithText("Choose").performClick()
        compose.onNodeWithContentDescription("Red color").assertIsDisplayed().performClick()
        assertEquals("#0C66E4", selectedColor.value)
        compose.onNodeWithText("Done").performClick()

        assertEquals("#EF4444", selectedColor.value)
        compose.onNodeWithText("#EF4444").assertIsDisplayed()
    }

    @Test
    fun boardKeepsColumnCreationOutOfFiltersAndDiscoversItThroughColumns() {
        val boardState =
            mutableStateOf(
                BoardUiState(
                    workspaceId = 7,
                    boardId = 9,
                    read =
                        fixtureBoardRead(
                            board = Board(9, name = "Roadmap"),
                            columns =
                                listOf(
                                    KanbanColumn(1, 9, "Open", 0),
                                    KanbanColumn(2, 9, "Done", 1),
                                ),
                            tasks =
                                listOf(
                                    KanbanTask(11, 9, "Prepare", category = "Open"),
                                    KanbanTask(12, 9, "Ship", category = "Done"),
                                ),
                        ),
                ),
            )

        compose.setContent {
            MaterialTheme {
                KanbanBoardScreen(
                    state = boardState.value,
                    navigation = boardNavigationActions(),
                    contentActions = boardContentActions(),
                    columnActions =
                        boardColumnActions {
                            val order =
                                boardState.value.read.headers.items
                                    .map { it.column }
                                    .sortedBy(KanbanColumn::position)
                                    .map(KanbanColumn::id)
                            boardState.value =
                                boardState.value.copy(
                                    columnsVisible = true,
                                    columnManager = ColumnManagerUiState(order, order),
                                )
                        },
                )
            }
        }

        compose.onNodeWithText("All 2").assertIsDisplayed()
        compose.onNodeWithText("Open 1").assertIsDisplayed()
        compose.onNodeWithText("Done 1").assertIsDisplayed()
        compose.onAllNodesWithText("Add column").assertCountEquals(0)
        compose.onNodeWithContentDescription("Manage columns").assertIsDisplayed().performClick()
        compose.onNodeWithText("Add column").assertIsDisplayed()
    }

    @Test
    fun featureDenialDistinguishesViewPlansFromBillingUnavailableRetry() {
        val error =
            mutableStateOf<AppError>(
                AppError.FeatureDenied(
                    message = "Your plan includes one workspace.",
                    feature = "max_workspaces",
                    billingState = "limited",
                ),
            )
        var viewPlansInvocations = 0
        var retryInvocations = 0

        compose.setContent {
            MaterialTheme {
                OperationErrorMessage(
                    error = error.value,
                    actions =
                        OperationErrorActions(
                            retry = { retryInvocations += 1 },
                            viewPlans = { viewPlansInvocations += 1 },
                        ),
                )
            }
        }

        compose.onNodeWithText("Workspace limit reached").assertIsDisplayed()
        compose.onNodeWithText("View plans").assertIsDisplayed().performClick()
        assertEquals(1, viewPlansInvocations)
        assertEquals(0, retryInvocations)

        error.value =
            AppError.FeatureDenied(
                message = "internal entitlement diagnostics",
                feature = "max_workspaces",
                billingState = "unavailable",
            )
        compose.waitForIdle()

        compose.onAllNodesWithText("View plans").assertCountEquals(0)
        compose.onAllNodesWithText("internal entitlement diagnostics").assertCountEquals(0)
        compose.onNodeWithText("Billing is temporarily unavailable").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertIsDisplayed().performClick()
        assertEquals(1, retryInvocations)
    }

    private fun agendaTask(id: Int) =
        KanbanTask(
            id = id,
            boardId = 9,
            title = "Task $id",
            category = "Open",
            workspaceId = 7,
            workspaceName = "Product",
            boardName = "Roadmap",
            columnName = "Open",
        )

    private fun boardNavigationActions() = BoardNavigationActions({}, {}, {}, {}, {})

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

    private fun todayActions(
        openWorkspaceSelector: () -> Unit,
        requestQuickTask: () -> Unit,
        setFocus: (TodayFocus) -> Unit,
    ) = TodayActions(
        refresh = {},
        dismissError = {},
        setFocus = setFocus,
        toggleSection = {},
        openTask = {},
        openLists = {},
        workspace =
            TodayWorkspaceActions(
                openSelector = openWorkspaceSelector,
                dismissSelector = {},
                selectAll = {},
                selectWorkspace = {},
            ),
        quickTask =
            TodayQuickTaskActions(
                request = requestQuickTask,
                selectWorkspace = {},
                selectBoard = {},
                retryBoards = {},
                dismissPicker = {},
                confirmOpenBoards = {},
                dismissBoardRequirement = {},
            ),
        navigation =
            TodayNavigationActions(
                requestKora = {},
                navigate = {},
                consume = {},
            ),
    )
}
