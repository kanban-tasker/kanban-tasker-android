@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ViewKanban
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerLogo
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(
    state: MoreUiState,
    actions: AccountNavigationActions,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("more-header"),
                title = { Text("More") },
                actions = {
                    IconButton(onClick = actions.refresh, enabled = !state.refreshing) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh account")
                    }
                },
            )
        },
    ) { padding ->
        if (state.loading && state.user == null) {
            LoadingState("Loading account", Modifier.padding(padding))
            return@Scaffold
        }
        MoreContent(
            state = state,
            actions = actions,
            modifier = Modifier.padding(padding),
        )
    }
}

@Composable
private fun MoreContent(
    state: MoreUiState,
    actions: AccountNavigationActions,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { AccountSummary(state) }
        state.error?.let { error ->
            item { MoreError(error, actions) }
        }
        item {
            DestinationSection(
                title = "Work",
                destinations =
                    listOf(
                        AccountDestinationModel("Scheduler", Icons.Outlined.CalendarViewWeek, actions.scheduler),
                        AccountDestinationModel("Workspaces", Icons.Outlined.ViewKanban, actions.workspaces),
                        AccountDestinationModel("Lists", Icons.AutoMirrored.Outlined.List, actions.lists),
                    ),
            )
        }
        item {
            DestinationSection(
                title = "Connected services",
                destinations =
                    listOf(
                        AccountDestinationModel("Kora AI", Icons.Outlined.AutoAwesome, actions.ai),
                    ),
            )
        }
        item {
            DestinationSection(
                title = "Account & support",
                destinations =
                    listOfNotNull(
                        if (LocalCommerceVisible.current) AccountDestinationModel("Billing", Icons.Outlined.Payments, actions.billing) else null,
                        AccountDestinationModel("Account settings", Icons.Outlined.Settings, actions.settings),
                        AccountDestinationModel("Feedback", Icons.Outlined.Feedback, actions.feedback),
                    ),
            )
        }
        item {
            androidx.compose.foundation.layout
                .Spacer(Modifier.padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun MoreError(
    error: com.johnsontech.kanbantasker.core.common.AppError,
    actions: AccountNavigationActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OperationErrorBanner(
            error = error,
            actions = OperationErrorActions(retry = actions.refresh, viewPlans = actions.billing),
        )
        TextButton(onClick = actions.dismissError) { Text("Dismiss") }
    }
}

data class AccountNavigationActions(
    val scheduler: () -> Unit,
    val workspaces: () -> Unit,
    val lists: () -> Unit,
    val ai: () -> Unit,
    val billing: () -> Unit,
    val settings: () -> Unit,
    val feedback: () -> Unit,
    val refresh: () -> Unit,
    val dismissError: () -> Unit,
)

@Composable
private fun AccountSummary(state: MoreUiState) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth().testTag("more-account-summary"),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KanbanTaskerLogo(Modifier.size(56.dp), contentDescription = null)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    state.user?.displayName?.takeIf(String::isNotBlank) ?: "Kanban Tasker account",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    state.user?.email?.takeIf(String::isNotBlank) ?: "Account details unavailable",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    state.selectedWorkspace?.name ?: "No workspace selected",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private data class AccountDestinationModel(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@Composable
private fun DestinationSection(
    title: String,
    destinations: List<AccountDestinationModel>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            modifier = Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            destinations.forEachIndexed { index, destination ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ListItem(
                    headlineContent = { Text(destination.label) },
                    leadingContent = { Icon(destination.icon, contentDescription = null) },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.clickable(role = Role.Button, onClick = destination.onClick),
                )
            }
        }
    }
}
