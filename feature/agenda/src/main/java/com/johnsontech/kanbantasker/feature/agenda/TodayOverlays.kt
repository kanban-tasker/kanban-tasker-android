@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.runtime.Composable

@Composable
internal fun TodayOverlays(
    state: TodayUiState,
    actions: TodayActions,
) {
    if (state.workspaceSelectorVisible) {
        WorkspaceSelectorSheet(state, actions.workspace, actions.viewPlans)
    }
    when (state.quickTask.picker) {
        TodayQuickTaskPicker.NONE -> Unit
        TodayQuickTaskPicker.WORKSPACE -> AgendaQuickTaskWorkspaceSheet(state.workspaces, actions.quickTask, state.workspaceChoices)
        TodayQuickTaskPicker.BOARD -> AgendaQuickTaskBoardSheet(state.quickTask, actions.quickTask, actions.viewPlans)
    }
    state.boardRequirement?.let { requirement ->
        AgendaBoardRequiredDialog(requirement, actions.quickTask)
    }
}

@Composable
private fun WorkspaceSelectorSheet(
    state: TodayUiState,
    actions: TodayWorkspaceActions,
    viewPlans: () -> Unit,
) {
    AgendaWorkspaceSelectorSheet(
        title = "Workspace scope",
        allWorkspacesSupportingText =
            "Keep ${state.selectedWorkspace?.name ?: "the current workspace"} selected elsewhere",
        state =
            AgendaWorkspaceSelectorState(
                workspaces = state.workspaces,
                selectedWorkspaceId = state.selectedWorkspaceId,
                allWorkspaces = state.allWorkspaces,
                selectingWorkspace = state.selectingWorkspace,
                error = state.error,
                choices = state.workspaceChoices,
            ),
        actions =
            AgendaWorkspaceSelectorActions(
                dismiss = actions.dismissSelector,
                selectAll = actions.selectAll,
                selectWorkspace = actions.selectWorkspace,
                retry = actions.retrySelection,
                choices = actions.choices,
            ),
        viewPlans = viewPlans,
    )
}
