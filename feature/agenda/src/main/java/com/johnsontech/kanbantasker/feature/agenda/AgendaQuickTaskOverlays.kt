@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.BoardChoiceContent
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceContent
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState

@Composable
internal fun AgendaQuickTaskWorkspaceSheet(
    workspaces: List<Workspace>,
    actions: AgendaQuickTaskActions,
    choices: WorkspaceChoiceState? = null,
) {
    KanbanModalSheet(
        title = "Create task in",
        supportingText = "Choose a workspace. Your agenda scope will not change.",
        onDismissRequest = actions.dismissPicker,
    ) {
        if (choices != null) {
            WorkspaceChoiceContent(choices, null, actions.workspaceChoices, select = actions.selectWorkspace)
        } else {
            workspaces.forEach { workspace ->
                ListItem(
                    headlineContent = { Text(workspace.name) },
                    supportingContent = { Text("${workspace.boardCount} boards") },
                    leadingContent = { Icon(Icons.Outlined.Workspaces, contentDescription = null) },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                    modifier =
                        Modifier.fillMaxWidth().clickable(role = Role.Button) {
                            actions.selectWorkspace(workspace.id)
                        },
                )
            }
        }
    }
}

@Composable
internal fun AgendaQuickTaskBoardSheet(
    state: AgendaQuickTaskState,
    actions: AgendaQuickTaskActions,
    viewPlans: () -> Unit,
) {
    KanbanModalSheet(
        title = "Choose a board",
        supportingText = state.workspaceName?.takeIf(String::isNotBlank),
        onDismissRequest = actions.dismissPicker,
    ) {
        when {
            state.loading -> CircularProgressIndicator(Modifier.padding(24.dp))
            state.failure != null ->
                OperationErrorMessage(
                    error = state.failure,
                    actions = OperationErrorActions(retry = actions.retryBoards, viewPlans = viewPlans),
                    modifier = Modifier.padding(24.dp),
                )
            state.boardChoices != null -> BoardChoiceContent(state.boardChoices, actions.boardChoices, select = actions.selectBoard)
            else ->
                state.boards.forEach { board ->
                    ListItem(
                        headlineContent = { Text(board.name) },
                        supportingContent = { board.description?.takeIf(String::isNotBlank)?.let { Text(it) } },
                        trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                        modifier =
                            Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                actions.selectBoard(board.id)
                            },
                    )
                }
        }
    }
}

@Composable
internal fun AgendaBoardRequiredDialog(
    requirement: AgendaBoardRequirement,
    actions: AgendaQuickTaskActions,
) {
    AlertDialog(
        onDismissRequest = actions.dismissBoardRequirement,
        title = { Text("Create a board first") },
        text = { Text(requirement.message) },
        confirmButton = {
            TextButton(onClick = actions.confirmOpenBoards) { Text("Open Boards") }
        },
        dismissButton = {
            TextButton(onClick = actions.dismissBoardRequirement) { Text("Not now") }
        },
    )
}
