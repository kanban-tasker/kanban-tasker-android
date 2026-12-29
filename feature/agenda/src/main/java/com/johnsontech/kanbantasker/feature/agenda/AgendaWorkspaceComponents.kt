@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceActions
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceContent
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState

data class AgendaWorkspaceSelectorState(
    val workspaces: List<Workspace>,
    val selectedWorkspaceId: Int?,
    val allWorkspaces: Boolean,
    val selectingWorkspace: Boolean,
    val error: AppError?,
    val choices: WorkspaceChoiceState? = null,
)

data class AgendaWorkspaceSelectorActions(
    val dismiss: () -> Unit,
    val selectAll: () -> Unit,
    val selectWorkspace: (Int) -> Unit,
    val retry: () -> Unit,
    val choices: WorkspaceChoiceActions = WorkspaceChoiceActions(),
)

@Composable
internal fun AgendaWorkspaceContextCard(
    headline: String,
    supporting: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(onClick = onClick, modifier = modifier.fillMaxWidth()) {
        ListItem(
            leadingContent = { Icon(Icons.Outlined.Workspaces, contentDescription = null) },
            headlineContent = { Text(headline) },
            supportingContent = { Text(supporting) },
            trailingContent = { Icon(Icons.Outlined.ExpandMore, contentDescription = "Choose workspace scope") },
        )
    }
}

@Composable
internal fun AgendaWorkspaceSelectorSheet(
    title: String,
    allWorkspacesSupportingText: String,
    state: AgendaWorkspaceSelectorState,
    actions: AgendaWorkspaceSelectorActions,
    viewPlans: () -> Unit,
) {
    KanbanModalSheet(
        title = title,
        supportingText = "All workspaces changes this view only.",
        onDismissRequest = actions.dismiss,
    ) {
        AgendaWorkspaceSelectorItem(
            headline = "All workspaces",
            supporting = allWorkspacesSupportingText,
            selected = state.allWorkspaces,
            enabled = !state.selectingWorkspace,
            onClick = actions.selectAll,
        )
        HorizontalDivider()
        if (state.choices != null) {
            WorkspaceChoiceContent(
                state = state.choices,
                selectedId = state.selectedWorkspaceId.takeUnless { state.allWorkspaces },
                actions = actions.choices,
                select = actions.selectWorkspace,
                enabled = !state.selectingWorkspace,
            )
        } else {
            state.workspaces.forEach { workspace ->
                AgendaWorkspaceSelectorItem(
                    headline = workspace.name,
                    supporting = "${workspace.boardCount} boards · ${workspace.listCount} lists",
                    selected = !state.allWorkspaces && workspace.id == state.selectedWorkspaceId,
                    enabled = !state.selectingWorkspace,
                    onClick = { actions.selectWorkspace(workspace.id) },
                )
            }
        }
        state.error?.let { failure ->
            OperationErrorMessage(
                error = failure,
                actions = OperationErrorActions(retry = actions.retry, viewPlans = viewPlans),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        if (state.selectingWorkspace) {
            CircularProgressIndicator(Modifier.padding(24.dp))
        }
    }
}

@Composable
private fun AgendaWorkspaceSelectorItem(
    headline: String,
    supporting: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(headline) },
        supportingContent = { Text(supporting) },
        trailingContent = {
            if (selected) Icon(Icons.Outlined.Check, contentDescription = "Selected")
        },
        modifier =
            Modifier.fillMaxWidth().semantics { this.selected = selected }.clickable(
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            ),
    )
}
