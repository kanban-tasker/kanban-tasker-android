@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.model.AccountDeletionSummary
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("LongParameterList")
fun DeleteAccountScreen(
    state: DeleteAccountUiState,
    appleReauthorizationReady: Boolean,
    onLoad: () -> Unit,
    onBack: () -> Unit,
    onConfirmationChange: (String) -> Unit,
    onDelete: () -> Unit,
    onAppleReauthorize: (() -> Unit)?,
    onRetry: () -> Unit,
    onViewPlans: () -> Unit,
    onOpenSubscriptionManagement: (String) -> Unit,
    onDismissFeedback: () -> Unit = {},
) {
    LaunchedEffect(Unit) { onLoad() }
    val hasLinkedAppleIdentity = state.identities.any { identity -> identity.provider.equals("apple", true) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Delete account") },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !state.deleting) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
                    }
                },
            )
        },
    ) { padding ->
        DeleteAccountContent(
            state = state,
            confirmation = state.confirmation,
            hasLinkedAppleIdentity = hasLinkedAppleIdentity,
            appleReauthorizationReady = appleReauthorizationReady,
            onConfirmationChange = onConfirmationChange,
            onDelete = onDelete,
            onAppleReauthorize = onAppleReauthorize,
            onRetry = onRetry,
            onViewPlans = onViewPlans,
            onOpenSubscriptionManagement = onOpenSubscriptionManagement,
            onDismissFeedback = onDismissFeedback,
            modifier = Modifier.padding(padding),
        )
    }
}

@Composable
@Suppress("LongParameterList")
private fun DeleteAccountContent(
    state: DeleteAccountUiState,
    confirmation: String,
    hasLinkedAppleIdentity: Boolean,
    appleReauthorizationReady: Boolean,
    onConfirmationChange: (String) -> Unit,
    onDelete: () -> Unit,
    onAppleReauthorize: (() -> Unit)?,
    onRetry: () -> Unit,
    onViewPlans: () -> Unit,
    onOpenSubscriptionManagement: (String) -> Unit,
    onDismissFeedback: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("This permanently removes your Kanban Tasker cloud account.", style = MaterialTheme.typography.headlineSmall)
        state.operationFeedback?.let { feedback ->
            DeleteAccountOperationFeedback(feedback, onRetry, onViewPlans)
            TextButton(onClick = onDismissFeedback) { Text("Dismiss") }
        }
        val summary = state.summary
        if (summary == null) {
            Text(if (state.loading) "Loading deletion impact…" else "Deletion impact is unavailable.")
            return@Column
        }
        AccountDeletionSummaryCard(
            summary = summary,
            hasLinkedAppleIdentity = hasLinkedAppleIdentity,
            appleReauthorizationReady = appleReauthorizationReady,
            onAppleReauthorize = onAppleReauthorize,
            onOpenSubscriptionManagement = onOpenSubscriptionManagement,
        )
        OutlinedTextField(
            value = confirmation,
            onValueChange = onConfirmationChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(summary.confirmationText) },
            enabled = !state.deleting,
        )
        Button(
            onClick = onDelete,
            enabled =
                summary.canDelete &&
                    confirmation == summary.confirmationText &&
                    !state.deleting &&
                    (!hasLinkedAppleIdentity || appleReauthorizationReady),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) { Text(if (state.deleting) "Deleting account" else "Permanently delete account") }
    }
}

@Composable
private fun DeleteAccountOperationFeedback(
    feedback: AccountOperationFeedback,
    onRetry: () -> Unit,
    onViewPlans: () -> Unit,
) {
    when (feedback) {
        is AccountOperationFeedback.Failure ->
            OperationErrorBanner(
                error = feedback.error,
                actions = OperationErrorActions(retry = onRetry, viewPlans = onViewPlans),
            )
        is AccountOperationFeedback.Success -> Text(feedback.message)
        is AccountOperationFeedback.PartialFailure -> Text(feedback.message)
    }
}

@Composable
private fun AccountDeletionSummaryCard(
    summary: AccountDeletionSummary,
    hasLinkedAppleIdentity: Boolean,
    appleReauthorizationReady: Boolean,
    onAppleReauthorize: (() -> Unit)?,
    onOpenSubscriptionManagement: (String) -> Unit,
) {
    OutlinedCard(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${summary.workspaceCount} workspaces · ${summary.boardCount} boards · ${summary.taskCount} tasks")
            Text("${summary.listCount} lists · ${summary.linkedIdentityCount} linked identities")
            if (LocalCommerceVisible.current) {
                summary.externalSubscriptionManagementMessage?.let { message ->
                    Text(message, color = MaterialTheme.colorScheme.error)
                }
                accountDeletionManagementDestination(summary)?.let { destination ->
                    OutlinedButton(onClick = { onOpenSubscriptionManagement(destination.url) }) {
                        Text(destination.label)
                    }
                }
            }
            if (hasLinkedAppleIdentity && onAppleReauthorize == null) {
                Text("This account requires Apple verification. Use your server's web app to finish deleting it.")
            } else if (hasLinkedAppleIdentity && onAppleReauthorize != null) {
                Button(onClick = onAppleReauthorize) {
                    Text(if (appleReauthorizationReady) "Apple identity reauthorized" else "Reauthorize with Apple")
                }
            }
        }
    }
}

data class SubscriptionManagementDestination(
    val label: String,
    val url: String,
)

internal fun accountDeletionManagementDestination(summary: AccountDeletionSummary): SubscriptionManagementDestination? {
    if (!summary.billingRequiresExternalSubscriptionManagement) return null
    val provider = summary.billingProvider.orEmpty().lowercase()
    val mode = summary.billingManagementMode.orEmpty().lowercase()
    return when {
        provider == "apple" || mode == "app_store" ->
            SubscriptionManagementDestination(
                label = "Manage Apple subscription",
                url = "https://apps.apple.com/account/subscriptions",
            )
        provider == "google_play" || mode == "play_store" ->
            SubscriptionManagementDestination(
                label = "Manage in Google Play",
                url = "https://play.google.com/store/account/subscriptions",
            )
        else -> null
    }
}
