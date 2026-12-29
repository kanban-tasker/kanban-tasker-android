package com.johnsontech.kanbantasker.feature.agenda

import org.junit.Assert.assertEquals
import org.junit.Test

class MyPlateActionsTest {
    @Test
    fun `copied actions use the current navigation callback`() {
        var originalCalls = 0
        var openedTarget: MyPlateTaskTarget? = null
        val original = actions { originalCalls += 1 }
        val copied = original.copy(navigation = original.navigation.copy(openTask = { openedTarget = it }))
        val target = MyPlateTaskTarget(1, 11, 101)

        copied.openTask("today", target, 7)

        assertEquals(target, openedTarget)
        assertEquals(0, originalCalls)
    }

    @Test
    fun `owned callback receives the original window and never falls back`() {
        var navigationCalls = 0
        var ownedCalls = 0
        val target = MyPlateTaskTarget(1, 11, 101)
        val original = actions { navigationCalls += 1 }
        val copied =
            original.copy(
                openWindowTask = { key, receivedTarget, generation ->
                    assertEquals("today", key)
                    assertEquals(target, receivedTarget)
                    assertEquals(7L, generation)
                    ownedCalls += 1
                },
            )

        copied.openTask("today", target, 7)

        assertEquals(1, ownedCalls)
        assertEquals(0, navigationCalls)
    }

    private fun actions(openTask: (MyPlateTaskTarget) -> Unit) =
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
            navigation = MyPlateNavigationActions(openKora = {}, openTask = openTask, navigate = {}, consume = {}),
            viewPlans = {},
        )
}
