@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.NotificationPreferences
import com.johnsontech.kanbantasker.core.model.UserIdentity
import com.johnsontech.kanbantasker.core.ui.DescriptionPreviewSettings
import com.johnsontech.kanbantasker.core.ui.LoadingState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSettingsScreen(
    state: AccountSettingsUiState,
    actions: AccountSettingsActions,
    onBack: () -> Unit,
    about: AccountAboutInfo = AccountAboutInfo(),
    hostedProviders: Boolean = true,
    providers: Set<AccountIdentityProvider> = if (hostedProviders) AccountIdentityProvider.entries.toSet() else emptySet(),
) {
    var unlinking by remember { mutableStateOf<UserIdentity?>(null) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                modifier = Modifier.testTag("account-settings-header"),
                title = { Text("Account settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
                    }
                },
            )
        },
    ) { padding ->
        if (state.loading && state.user == null) {
            LoadingState("Loading account settings", Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.operationFeedback?.let { feedback ->
                item { AccountOperationFeedback(feedback, actions) }
            }
            item { AccountDetailsSection(state, actions) }
            if (providers.isNotEmpty()) {
                item { IdentitySettings(state, actions, providers, onUnlink = { unlinking = it }) }
            }
            item { if (LocalCommerceVisible.current) BillingContactSettings(state, actions) }
            item { ImportIntegrationSettings(actions.openMicrosoftTodo) }
            item { WorkspaceDisplaySettings(state, actions) }
            state.preferences?.let { preferences ->
                item { NotificationSettings(preferences, state.savingPreferences, actions.savePreferences, hostedProviders) }
            }
            item { DestinationSettings(actions) }
            item { AboutSettings(about, actions) }
            item { DangerZone(actions) }
            item { Spacer(Modifier.padding(bottom = 4.dp)) }
        }
    }
    unlinking?.let { identity ->
        val survivingIdentities = state.identities.filter { it.id != identity.id && it.canVerifyWith(providers) }
        if (survivingIdentities.isEmpty()) return@let
        UnlinkIdentityDialog(
            identity = identity,
            survivingIdentities = survivingIdentities,
            preferredSurvivingIdentityId =
                state.user?.currentIdentityId?.takeIf { currentId ->
                    survivingIdentities.any { it.id == currentId }
                },
            onConfirm = { survivingIdentityId ->
                actions.unlinkIdentity(identity.id, survivingIdentityId)
                unlinking = null
            },
            onDismiss = { unlinking = null },
        )
    }
}

@Composable
private fun WorkspaceDisplaySettings(
    state: AccountSettingsUiState,
    actions: AccountSettingsActions,
) {
    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        WorkspaceSettings(state, actions)
        DescriptionPreviewSettings()
    }
}

data class AccountSettingsActions(
    val refreshAccount: () -> Unit,
    val refreshWorkspace: () -> Unit,
    val linkApple: () -> Unit,
    val linkMicrosoft: () -> Unit,
    val linkGoogle: () -> Unit,
    val unlinkIdentity: (Int, Int) -> Unit,
    val changeBillingEmail: (String) -> Unit,
    val saveBillingEmail: () -> Unit,
    val savePreferences: (NotificationPreferences) -> Unit,
    val openBilling: () -> Unit,
    val openMicrosoftTodo: () -> Unit,
    val openFeedback: () -> Unit,
    val openDeleteAccount: () -> Unit,
    val signOut: () -> Unit,
    val retryOperation: () -> Unit,
    val dismissFeedback: () -> Unit,
    val openExternalUri: (String) -> Unit,
    val openPrivacy: (() -> Unit)? = null,
    val openSupport: (() -> Unit)? = null,
    val openPlayReview: () -> Unit = {},
)

data class AccountAboutInfo(
    val appName: String = "Kanban Tasker",
    val versionName: String = "",
    val versionCode: Long = 0,
    val environmentLabel: String? = null,
    val reviewAvailable: Boolean = false,
)
