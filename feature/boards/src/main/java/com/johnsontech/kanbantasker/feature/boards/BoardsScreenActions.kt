package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceActions

data class BoardsNavigationActions(
    val openBoard: (workspaceId: Int, boardId: Int) -> Unit,
    val viewPlans: () -> Unit,
)

data class BoardsActions(
    val refresh: () -> Unit,
    val selectWorkspace: (Int) -> Unit,
    val search: (String) -> Unit,
    val openCreate: () -> Unit,
    val openEdit: (BoardCatalogItem) -> Unit,
    val dismissEditor: () -> Unit,
    val updateName: (String) -> Unit,
    val updateDescription: (String) -> Unit,
    val submitEditor: () -> Unit,
    val archive: (Int) -> Unit,
    val clearError: () -> Unit,
    val inspect: (BoardCatalogItem) -> Unit = {},
    val loadMore: () -> Unit = {},
    val startOfList: () -> Unit = {},
    val rememberViewport: (BoardCatalogViewport) -> Unit = {},
    val openWorkspaceChoices: () -> Unit = {},
    val closeWorkspaceChoices: () -> Unit = {},
    val workspaceChoices: WorkspaceChoiceActions = WorkspaceChoiceActions(),
)
