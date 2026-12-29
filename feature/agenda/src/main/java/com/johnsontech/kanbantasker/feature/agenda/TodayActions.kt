package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceActions

data class TodayWorkspaceActions(
    val openSelector: () -> Unit,
    val dismissSelector: () -> Unit,
    val selectAll: () -> Unit,
    val selectWorkspace: (Int) -> Unit,
    val retrySelection: () -> Unit = {},
    val choices: WorkspaceChoiceActions = WorkspaceChoiceActions(),
)

typealias TodayQuickTaskActions = AgendaQuickTaskActions

data class TodayNavigationActions(
    val requestKora: () -> Unit,
    val navigate: (TodayNavigationIntent) -> Unit,
    val consume: () -> Unit,
)

data class TodayActions(
    val refresh: () -> Unit,
    val dismissError: () -> Unit,
    val setFocus: (TodayFocus) -> Unit,
    val toggleSection: (TodaySectionKind) -> Unit,
    val openTask: (Int) -> Unit,
    val openLists: () -> Unit,
    val workspace: TodayWorkspaceActions,
    val quickTask: TodayQuickTaskActions,
    val navigation: TodayNavigationActions,
    val viewPlans: () -> Unit = {},
    val loadMore: (TodaySectionKind) -> Unit = {},
    val loadPrevious: (TodaySectionKind) -> Unit = {},
    val rememberViewport: (TodaySectionKind, Int, Int) -> Unit = { _, _, _ -> },
)
