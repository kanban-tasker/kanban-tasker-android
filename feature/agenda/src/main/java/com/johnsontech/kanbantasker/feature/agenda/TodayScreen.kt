@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.ui.AgendaDisplayMenu
import com.johnsontech.kanbantasker.core.ui.AgendaDisplayScope
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner
import com.johnsontech.kanbantasker.core.ui.OperationErrorSnackbarEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    state: TodayUiState,
    actions: TodayActions,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val errorActions = OperationErrorActions(retry = actions.refresh, viewPlans = actions.viewPlans)
    val loadedError = state.error.takeIf { state.agenda != null && !state.workspaceSelectorVisible }
    OperationErrorSnackbarEffect(
        error = loadedError,
        hostState = snackbarHostState,
        actions = errorActions,
        onConsumed = { captured -> if (state.error === captured) actions.dismissError() },
    )
    DeliverTodayNavigation(state.navigationIntent, actions.navigation)
    TodayOverlays(state, actions)
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TodayTopAppBar(
                refreshing = state.refreshing,
                onRefresh = actions.refresh,
                onOpenKora = actions.navigation.requestKora,
            )
        },
    ) { padding ->
        when {
            state.loading && state.agenda == null -> LoadingState("Loading today", Modifier.padding(padding))
            state.error != null && state.agenda == null ->
                OperationErrorBanner(
                    error = state.error,
                    actions = errorActions,
                    modifier = Modifier.padding(padding).padding(20.dp),
                )
            else ->
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = actions.refresh,
                    modifier = Modifier.fillMaxSize().padding(padding),
                ) {
                    AgendaDisplayScope(AgendaDisplayPage.TODAY) {
                        TodayDashboard(state, actions)
                    }
                }
        }
    }
}

@Composable
private fun DeliverTodayNavigation(
    intent: TodayNavigationIntent?,
    actions: TodayNavigationActions,
) {
    LaunchedEffect(intent) {
        if (intent == null) return@LaunchedEffect
        try {
            actions.navigate(intent)
        } finally {
            actions.consume()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodayTopAppBar(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenKora: () -> Unit,
) {
    TopAppBar(
        modifier = Modifier.testTag("today-header"),
        title = { Text("Today") },
        actions = {
            AgendaDisplayMenu(AgendaDisplayPage.TODAY)
            IconButton(onClick = onRefresh, enabled = !refreshing) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Today")
            }
            IconButton(onClick = onOpenKora) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = "Open Kora")
            }
        },
    )
}

/** Compatibility overload retained while the app route adopts [TodayActions]. */
@Composable
fun TodayScreen(
    state: TodayUiState,
    onRefresh: () -> Unit,
    onToggleScope: () -> Unit,
    onOpenTask: (Int) -> Unit,
    onOpenLists: () -> Unit,
) {
    TodayScreen(
        state = state,
        actions =
            TodayActions(
                refresh = onRefresh,
                dismissError = {},
                setFocus = {},
                toggleSection = {},
                openTask = onOpenTask,
                openLists = onOpenLists,
                workspace =
                    TodayWorkspaceActions(
                        openSelector = onToggleScope,
                        dismissSelector = {},
                        selectAll = onToggleScope,
                        selectWorkspace = {},
                    ),
                quickTask =
                    TodayQuickTaskActions(
                        request = {},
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
                viewPlans = {},
            ),
    )
}
