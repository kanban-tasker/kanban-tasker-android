@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.UserIdentity
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner

@Composable
internal fun AccountOperationFeedback(
    feedback: AccountOperationFeedback,
    actions: AccountSettingsActions,
) {
    when (feedback) {
        is AccountOperationFeedback.Failure ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                OperationErrorBanner(
                    error = feedback.error,
                    actions = OperationErrorActions(retry = actions.retryOperation, viewPlans = actions.openBilling),
                )
                TextButton(onClick = actions.dismissFeedback) { Text("Dismiss") }
            }

        is AccountOperationFeedback.PartialFailure ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    feedback.message,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OperationErrorBanner(
                    error = feedback.error,
                    actions = OperationErrorActions(retry = actions.retryOperation, viewPlans = actions.openBilling),
                )
                TextButton(onClick = actions.dismissFeedback) { Text("Dismiss") }
            }

        is AccountOperationFeedback.Success ->
            OutlinedCard(
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        feedback.message,
                        Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    TextButton(onClick = actions.dismissFeedback) { Text("Dismiss") }
                }
            }
    }
}

@Composable
internal fun AccountDetailsSection(
    state: AccountSettingsUiState,
    actions: AccountSettingsActions,
) {
    SettingsSection("Account") {
        DetailRow("Signed in as", state.user?.email ?: "Unavailable")
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        DetailRow("Display name", state.user?.displayName ?: "Unavailable")
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        DetailRow("Workspace", state.selectedWorkspace?.name ?: "No workspace selected")
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        TextButton(onClick = actions.refreshAccount, enabled = !state.refreshing) {
            Icon(Icons.Outlined.Refresh, contentDescription = null)
            Text(if (state.refreshing) "Refreshing account and access" else "Refresh account & access")
        }
        TextButton(onClick = actions.refreshWorkspace, enabled = !state.refreshingWorkspace) {
            Icon(Icons.Outlined.Refresh, contentDescription = null)
            Text(if (state.refreshingWorkspace) "Refreshing workspace" else "Refresh workspace")
        }
        TextButton(onClick = actions.signOut) {
            Icon(
                Icons.AutoMirrored.Outlined.Logout,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
            Text("Sign out", color = MaterialTheme.colorScheme.error)
        }
    }
}

internal fun UserIdentity.canVerifyWith(providers: Set<AccountIdentityProvider>) =
    providers.any { provider.equals(it.name, ignoreCase = true) }

@Composable
internal fun IdentitySettings(
    state: AccountSettingsUiState,
    actions: AccountSettingsActions,
    providers: Set<AccountIdentityProvider>,
    onUnlink: (UserIdentity) -> Unit,
) {
    SettingsSection("Sign-in methods") {
        state.identities.forEachIndexed { index, identity ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            IdentityRow(
                identity = identity,
                isCurrentSessionIdentity = identity.id == state.user?.currentIdentityId,
                unlinkEnabled =
                    state.identityOperationId == null &&
                        state.identities.any { it.id != identity.id && it.canVerifyWith(providers) },
                operationInProgress = state.identityOperationId == identity.id,
                onUnlink = { onUnlink(identity) },
            )
        }
        if (state.identities.isNotEmpty()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        val hasApple = state.identities.any { it.provider.equals("apple", true) }
        val hasMicrosoft = state.identities.any { it.provider.equals("microsoft", true) }
        val hasGoogle = state.identities.any { it.provider.equals("google", true) }
        if (AccountIdentityProvider.APPLE in providers) TextButton(onClick = actions.linkApple, enabled = state.providerLinkInProgress == null) {
            Icon(Icons.Outlined.Link, contentDescription = null)
            Text(providerLinkLabel(AccountIdentityProvider.APPLE, hasApple, state.providerLinkInProgress))
        }
        if (AccountIdentityProvider.MICROSOFT in providers) TextButton(onClick = actions.linkMicrosoft, enabled = state.providerLinkInProgress == null) {
            Icon(Icons.Outlined.Link, contentDescription = null)
            Text(providerLinkLabel(AccountIdentityProvider.MICROSOFT, hasMicrosoft, state.providerLinkInProgress))
        }
        if (AccountIdentityProvider.GOOGLE in providers) TextButton(onClick = actions.linkGoogle, enabled = state.providerLinkInProgress == null) {
            Icon(Icons.Outlined.Link, contentDescription = null)
            Text(providerLinkLabel(AccountIdentityProvider.GOOGLE, hasGoogle, state.providerLinkInProgress))
        }
        if (state.identities.size <= 1) {
            Text(
                "Link another sign-in method before removing the current one.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

private fun providerLinkLabel(
    provider: AccountIdentityProvider,
    alreadyLinked: Boolean,
    inProgress: AccountIdentityProvider?,
): String =
    when {
        inProgress == provider -> "Linking ${provider.displayName}"
        alreadyLinked -> "Link another ${provider.displayName} account"
        else -> "Link ${provider.displayName} account"
    }

@Composable
private fun IdentityRow(
    identity: UserIdentity,
    isCurrentSessionIdentity: Boolean,
    unlinkEnabled: Boolean,
    operationInProgress: Boolean,
    onUnlink: () -> Unit,
) {
    val provider = identity.provider.replaceFirstChar(Char::uppercase)
    ListItem(
        headlineContent = { Text(provider) },
        supportingContent = {
            Column {
                Text(identity.email ?: identity.displayName ?: "Linked account")
                Text(
                    if (identity.emailVerified) "Verified" else "Verification not reported",
                    style = MaterialTheme.typography.labelSmall,
                )
                if (isCurrentSessionIdentity) {
                    AssistChip(onClick = {}, enabled = false, label = { Text("Current session") })
                }
            }
        },
        trailingContent = {
            TextButton(onClick = onUnlink, enabled = unlinkEnabled && !operationInProgress) {
                Text(if (operationInProgress) "Removing" else "Unlink")
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
internal fun BillingContactSettings(
    state: AccountSettingsUiState,
    actions: AccountSettingsActions,
) {
    SettingsSection("Billing contact") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BillingEmailSelector(
                verifiedEmails = state.verifiedBillingEmails,
                selectedEmail = state.billingEmailDraft,
                enabled = !state.savingBillingContact,
                onSelected = actions.changeBillingEmail,
            )
            Text(
                "Used for receipts and billing notices. It does not control account access.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = actions.saveBillingEmail, enabled = state.canSaveBillingContact) {
                Text(if (state.savingBillingContact) "Saving" else "Save billing contact")
            }
        }
    }
}

@Composable
internal fun WorkspaceSettings(
    state: AccountSettingsUiState,
    actions: AccountSettingsActions,
) {
    SettingsSection("Workspace") {
        DetailRow("Current workspace", state.selectedWorkspace?.name ?: "No workspace selected")
        TextButton(onClick = actions.refreshWorkspace, enabled = !state.refreshingWorkspace) {
            Icon(Icons.Outlined.Refresh, contentDescription = null)
            Text("Refresh workspace")
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(
            value,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun UnlinkIdentityDialog(
    identity: UserIdentity,
    survivingIdentities: List<UserIdentity>,
    preferredSurvivingIdentityId: Int?,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialIdentityId =
        preferredSurvivingIdentityId
            ?: survivingIdentities.firstOrNull()?.id
            ?: 0
    var selectedIdentityId by remember(identity.id, initialIdentityId) { mutableIntStateOf(initialIdentityId) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unlink ${identity.provider.replaceFirstChar(Char::uppercase)}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "You will no longer be able to sign in with this identity. " +
                        "Devices signed in through the removed identity will be signed out.",
                )
                Text("Verify with a surviving sign-in method:", style = MaterialTheme.typography.labelLarge)
                survivingIdentities.forEach { survivingIdentity ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selectedIdentityId == survivingIdentity.id,
                            onClick = { selectedIdentityId = survivingIdentity.id },
                        )
                        Column {
                            Text(survivingIdentity.provider.replaceFirstChar(Char::uppercase))
                            Text(
                                survivingIdentity.email ?: survivingIdentity.displayName ?: "Linked account",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selectedIdentityId) },
                enabled = survivingIdentities.any { it.id == selectedIdentityId },
            ) {
                Text("Verify and unlink")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
