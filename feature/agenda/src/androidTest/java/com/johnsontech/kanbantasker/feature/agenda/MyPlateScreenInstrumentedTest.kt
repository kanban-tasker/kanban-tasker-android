package com.johnsontech.kanbantasker.feature.agenda

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.Workspace
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MyPlateScreenInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun commandCenterShowsCountsFiltersAndQualifiedTaskActions() {
        var koraOpens = 0
        var taskCreates = 0
        var openedTarget: MyPlateTaskTarget? = null
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                val actions = actions()
                MyPlateScreen(
                    state = state(),
                    actions =
                        actions.copy(
                            quickTask = actions.quickTask.copy(request = { taskCreates += 1 }),
                            navigation =
                                actions.navigation.copy(
                                    openKora = { koraOpens += 1 },
                                    openTask = { openedTarget = it },
                                ),
                        ),
                )
            }
        }

        assertHeaderGap()
        compose.onNodeWithText("1 task visible").assertIsDisplayed()
        compose.onNodeWithText("Filters (0)").assertIsDisplayed()
        compose.onNodeWithText("Open").assertIsDisplayed()
        compose.onNodeWithText("Task one").performClick()
        compose.onNodeWithContentDescription("Open Kora").performClick()
        compose.onNodeWithText("Task").performClick()

        compose.runOnIdle {
            assertEquals(MyPlateTaskTarget(1, 11, 101), openedTarget)
            assertEquals(1, koraOpens)
            assertEquals(1, taskCreates)
        }
    }

    @Test
    fun filterSheetOffersLowNoneArchiveResetAndDone() {
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                MyPlateScreen(
                    state = state().copy(filterDraft = MyPlateFilters()),
                    actions = actions(),
                )
            }
        }

        compose.onNodeWithTag("my-plate-priority-filter-low").assertExists()
        compose.onNodeWithTag("my-plate-priority-filter-none").assertExists()
        compose.onNodeWithTag("my-plate-include-archived").assertExists()
        compose.onNodeWithText("Reset").assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed()
    }

    @Test
    fun largeTextEmptyDashboardKeepsHeaderGapAndRefreshAction() {
        var refreshes = 0
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, 1.5f)) {
                KanbanTaskerTheme(dynamicColor = false) {
                    MyPlateScreen(
                        state = state().copy(agenda = MyPlateAgenda()),
                        actions = actions().copy(refresh = { refreshes += 1 }),
                    )
                }
            }
        }

        assertHeaderGap()
        compose.onNodeWithContentDescription("Refresh My Plate").performClick()
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    private fun assertHeaderGap() {
        val header = compose.onNodeWithTag("my-plate-header").fetchSemanticsNode().boundsInRoot
        val heading =
            compose
                .onNodeWithText("Work across your commitments")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        assertEquals(with(compose.density) { 8.dp.toPx() }, heading.top - header.bottom, 1f)
    }

    private fun state() =
        MyPlateUiState(
            agenda =
                MyPlateAgenda(
                    tasks =
                        listOf(
                            KanbanTask(
                                id = 101,
                                workspaceId = 1,
                                workspaceName = "Workspace",
                                boardId = 11,
                                boardName = "Board",
                                title = "Task one",
                                category = "Open",
                            ),
                        ),
                    boards = listOf(Board(11, 1, "Workspace", "Board")),
                ),
            workspaces = listOf(Workspace(1, "Workspace")),
            selectedWorkspaceId = 1,
            loading = false,
        )

    private fun actions() =
        MyPlateActions(
            setQuery = {},
            setGrouping = {},
            toggleGroup = {},
            refresh = {},
            dismissError = {},
            workspace =
                MyPlateWorkspaceActions(
                    openSelector = {},
                    dismissSelector = {},
                    selectAll = {},
                    selectWorkspace = {},
                    retrySelection = {},
                ),
            filters =
                MyPlateFilterActions(
                    open = {},
                    dismiss = {},
                    setDraftBoard = {},
                    setDraftPriority = {},
                    setDraftIncludeArchived = {},
                    resetDraft = {},
                    apply = {},
                    removeBoard = {},
                    removePriority = {},
                    removeArchived = {},
                ),
            quickTask =
                AgendaQuickTaskActions(
                    request = {},
                    selectWorkspace = {},
                    selectBoard = {},
                    retryBoards = {},
                    dismissPicker = {},
                    confirmOpenBoards = {},
                    dismissBoardRequirement = {},
                ),
            navigation =
                MyPlateNavigationActions(
                    openKora = {},
                    openTask = {},
                    navigate = {},
                    consume = {},
                ),
            viewPlans = {},
        )
}
