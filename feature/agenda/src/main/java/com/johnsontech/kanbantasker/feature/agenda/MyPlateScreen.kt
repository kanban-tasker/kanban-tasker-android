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
fun MyPlateScreen(
    state: MyPlateUiState,
    actions: MyPlateActions,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val errorActions = OperationErrorActions(retry = actions.refresh, viewPlans = actions.viewPlans)
    val loadedError = state.error.takeIf { state.hasContent && !state.workspaceSelectorVisible }
    OperationErrorSnackbarEffect(
        error = loadedError,
        hostState = snackbarHostState,
        actions = errorActions,
        onConsumed = { captured -> if (state.error === captured) actions.dismissError() },
    )
    DeliverMyPlateNavigation(state.navigationIntent, actions.navigation)
    MyPlateOverlays(state, actions)
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            MyPlateTopAppBar(
                refreshing = state.refreshing,
                onRefresh = actions.refresh,
                onOpenKora = actions.navigation.openKora,
            )
        },
    ) { padding ->
        when {
            state.loading && !state.hasContent -> LoadingState("Loading My Plate", Modifier.padding(padding))
            state.error != null && !state.hasContent ->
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
                    AgendaDisplayScope(AgendaDisplayPage.OVERVIEW) {
                        MyPlateDashboard(state, actions)
                    }
                }
        }
    }
}

@Composable
private fun DeliverMyPlateNavigation(
    intent: MyPlateNavigationIntent?,
    actions: MyPlateNavigationActions,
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
private fun MyPlateTopAppBar(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenKora: () -> Unit,
) {
    TopAppBar(
        modifier = Modifier.testTag("my-plate-header"),
        title = { Text("My Plate") },
        actions = {
            AgendaDisplayMenu(AgendaDisplayPage.OVERVIEW)
            IconButton(onClick = onRefresh, enabled = !refreshing) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh My Plate")
            }
            IconButton(onClick = onOpenKora) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = "Open Kora")
            }
        },
    )
}
