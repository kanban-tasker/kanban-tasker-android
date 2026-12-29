@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel
import com.johnsontech.kanbantasker.core.ui.ScrollPageContinuation

@Composable
internal fun MyPlateOverlays(
    state: MyPlateUiState,
    actions: MyPlateActions,
) {
    if (state.workspaceSelectorVisible) {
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
                    dismiss = actions.workspace.dismissSelector,
                    selectAll = actions.workspace.selectAll,
                    selectWorkspace = actions.workspace.selectWorkspace,
                    retry = actions.workspace.retrySelection,
                    choices = actions.workspace.choices,
                ),
            viewPlans = actions.viewPlans,
        )
    }
    state.filterDraft?.let { draft ->
        MyPlateFilterSheet(
            draft = draft,
            boardOptions = state.presentation.boardOptions,
            page = state.boardPage.takeIf { state.pagedContent != null },
            actions = actions,
        )
    }
    when (state.quickTask.picker) {
        AgendaQuickTaskPicker.NONE -> Unit
        AgendaQuickTaskPicker.WORKSPACE -> AgendaQuickTaskWorkspaceSheet(state.workspaces, actions.quickTask, state.workspaceChoices)
        AgendaQuickTaskPicker.BOARD -> AgendaQuickTaskBoardSheet(state.quickTask, actions.quickTask, actions.viewPlans)
    }
    state.boardRequirement?.let { requirement ->
        AgendaBoardRequiredDialog(requirement, actions.quickTask)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyPlateFilterSheet(
    draft: MyPlateFilters,
    boardOptions: List<MyPlateBoardOption>,
    page: MyPlateBoardPage?,
    actions: MyPlateActions,
) {
    KanbanModalSheet(
        title = "Filters",
        supportingText = "Narrow My Plate without changing the server-owned task data.",
        onDismissRequest = actions.filters.dismiss,
        actions = {
            TextButton(onClick = actions.filters.resetDraft) { Text("Reset") }
            TextButton(onClick = actions.filters.apply) { Text("Done") }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Board", style = MaterialTheme.typography.titleSmall)
            page?.let {
                OutlinedTextField(
                    value = it.query,
                    onValueChange = actions.filters.searchBoards,
                    label = { Text("Search boards or workspaces") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }
            BoardFilterOptions(draft.board, boardOptions, actions.filters.setDraftBoard, page, actions.filters)
            Text("Priority", style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MyPlatePriorityFilter.entries.forEach { priority ->
                    FilterChip(
                        selected = priority == draft.priority,
                        onClick = { actions.filters.setDraftPriority(priority) },
                        label = { Text(priority.label) },
                        modifier = Modifier.testTag("my-plate-priority-filter-${priority.name.lowercase()}"),
                    )
                }
            }
            ListItem(
                headlineContent = { Text("Include archived tasks") },
                supportingContent = { Text("Archived tasks remain excluded by default") },
                trailingContent = {
                    Switch(
                        checked = draft.includeArchived,
                        onCheckedChange = actions.filters.setDraftIncludeArchived,
                    )
                },
                modifier = Modifier.testTag("my-plate-include-archived"),
            )
        }
    }
}

@Composable
private fun BoardPageActions(
    page: MyPlateBoardPage,
    actions: MyPlateFilterActions,
) {
    page.error?.let {
        Text(it.message, color = MaterialTheme.colorScheme.error)
        TextButton(
            onClick = actions.retryBoards,
            enabled = !page.loading,
        ) { RecoveryActionLabel(if (page.invalidated) "Refresh boards" else "Retry boards") }
    }
    ScrollPageContinuation(
        "${page.query}:${page.readerGeneration}:${page.nextCursor}",
        page.position.hasMore && !page.invalidated && page.error == null,
        page.loading,
        {
            actions.continueBoards(
                page.readerGeneration,
                false,
                page.items
                    .firstOrNull()
                    ?.identity
                    ?.boardId,
                page.items
                    .lastOrNull()
                    ?.identity
                    ?.boardId,
            )
        },
    )
}

@Composable
private fun BoardFilterOptions(
    selected: MyPlateBoardIdentity?,
    boardOptions: List<MyPlateBoardOption>,
    onSelect: (MyPlateBoardIdentity?) -> Unit,
    page: MyPlateBoardPage?,
    actions: MyPlateFilterActions,
) {
    val list = rememberLazyListState()
    page?.let { MyPlateBoardViewportEffect(list, it, actions) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp), state = list) {
        item("all-boards") { BoardFilterOption("All boards", selected = selected == null) { onSelect(null) } }
        if (page?.position?.hasEarlier == true) {
            item("previous-boards") {
                TextButton(
                    onClick = {
                        actions.continueBoards(
                            page.readerGeneration,
                            true,
                            page.items
                                .firstOrNull()
                                ?.identity
                                ?.boardId,
                            page.items
                                .lastOrNull()
                                ?.identity
                                ?.boardId,
                        )
                    },
                    enabled =
                        !page.loading && page.error == null,
                ) { Text("Previous boards") }
            }
        }
        items(boardOptions, key = { "${it.identity.workspaceId}:${it.identity.boardId}" }) { board ->
            BoardFilterOption(board.displayName, selected = selected == board.identity) {
                onSelect(board.identity)
            }
        }
        item("board-page-status") { page?.let { BoardPageActions(it, actions) } }
    }
}

@Composable
private fun BoardFilterOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = onClick),
    )
}
