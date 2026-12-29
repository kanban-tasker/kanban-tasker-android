package com.johnsontech.kanbantasker.navigation

import com.johnsontech.kanbantasker.feature.boards.TaskEditorUiState
import com.johnsontech.kanbantasker.feature.shell.AppRoute
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskEditorRouteOwnershipTest {
    private val createRoute = AppRoute.TaskEditor(workspaceId = 9, boardId = 3)

    @Test
    fun newEditorOwnsItsCreateRouteBeforeSave() {
        val state =
            TaskEditorUiState(
                workspaceId = 9,
                routeBoardId = 3,
                boardId = 3,
                requestedTaskId = null,
                taskId = null,
            )

        assertTrue(state.ownsTaskEditorRoute(createRoute))
    }

    @Test
    fun newEditorStillOwnsItsCreateRouteAfterReceivingServerId() {
        val state =
            TaskEditorUiState(
                workspaceId = 9,
                routeBoardId = 3,
                boardId = 3,
                requestedTaskId = null,
                taskId = 73,
            )

        assertTrue(state.ownsTaskEditorRoute(createRoute))
    }

    @Test
    fun staleExistingEditorDoesNotOwnCreateRouteOnSameBoard() {
        val state =
            TaskEditorUiState(
                workspaceId = 9,
                routeBoardId = 3,
                boardId = 3,
                requestedTaskId = 41,
                taskId = 41,
            )

        assertFalse(state.ownsTaskEditorRoute(createRoute))
    }

    @Test
    fun matchingExistingEditorOwnsItsRoute() {
        val route = createRoute.copy(taskId = 41)
        val state =
            TaskEditorUiState(
                workspaceId = 9,
                routeBoardId = 3,
                boardId = 3,
                requestedTaskId = 41,
                taskId = 41,
            )

        assertTrue(state.ownsTaskEditorRoute(route))
    }

    @Test
    fun missingExistingTaskDoesNotOwnItsRoute() {
        val route = createRoute.copy(taskId = 41)
        val state =
            TaskEditorUiState(
                workspaceId = 9,
                routeBoardId = 3,
                boardId = 3,
                requestedTaskId = 41,
                taskId = null,
            )

        assertFalse(state.ownsTaskEditorRoute(route))
    }

    @Test
    fun editorDoesNotOwnRouteForAnotherWorkspaceOrBoard() {
        val state =
            TaskEditorUiState(
                workspaceId = 9,
                routeBoardId = 3,
                boardId = 3,
                requestedTaskId = null,
                taskId = 73,
            )

        assertFalse(state.ownsTaskEditorRoute(createRoute.copy(workspaceId = 10)))
        assertFalse(state.ownsTaskEditorRoute(createRoute.copy(boardId = 4)))
    }

    @Test
    fun taskEditorRemainsOwnedWhenConfigurationRecreatesOrAnotherRouteTemporarilyCoversIt() {
        val restoredBackStack = listOf(AppRoute.Today, createRoute)
        val coveredBackStack = restoredBackStack + AppRoute.Billing

        assertTrue(restoredBackStack.hasTaskEditorRoute())
        assertTrue(coveredBackStack.hasTaskEditorRoute())
    }

    @Test
    fun taskEditorCleanupIsRequestedOnlyAfterItsRouteLeavesTheBackStack() {
        val withoutEditor = listOf(AppRoute.Today, AppRoute.Billing)

        assertFalse(withoutEditor.hasTaskEditorRoute())
    }
}
