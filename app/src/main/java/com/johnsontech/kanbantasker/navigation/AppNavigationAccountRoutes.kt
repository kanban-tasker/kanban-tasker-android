@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.navigation

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.designsystem.LocalHostedCatalog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation3.runtime.NavKey
import com.johnsontech.kanbantasker.BuildConfig
import com.johnsontech.kanbantasker.canUseAppleSignIn
import com.johnsontech.kanbantasker.core.ui.ErrorState
import com.johnsontech.kanbantasker.feature.account.AccountAboutInfo
import com.johnsontech.kanbantasker.feature.account.AccountIdentityProvider
import com.johnsontech.kanbantasker.feature.account.AccountSettingsActions
import com.johnsontech.kanbantasker.feature.account.AccountSettingsRetryAction
import com.johnsontech.kanbantasker.feature.account.AccountSettingsScreen
import com.johnsontech.kanbantasker.feature.account.AccountSettingsViewModel
import com.johnsontech.kanbantasker.feature.account.DeleteAccountScreen
import com.johnsontech.kanbantasker.feature.account.DeleteAccountViewModel
import com.johnsontech.kanbantasker.feature.account.FeedbackScreen
import com.johnsontech.kanbantasker.feature.account.FeedbackViewModel
import com.johnsontech.kanbantasker.feature.billing.BillingScreen
import com.johnsontech.kanbantasker.feature.shell.AppRoute

@Composable
internal fun AppNavigationHost.AccountRoute(
    route: NavKey,
    backStack: MutableList<NavKey>,
) {
    when (route) {
        AppRoute.Billing -> if (LocalCommerceVisible.current) {
            BillingRoute(backStack)
        } else {
            androidx.compose.runtime.LaunchedEffect(Unit) { backStack.remove(AppRoute.Billing) }
        }
        AppRoute.AccountSettings -> AccountSettingsRoute(backStack)
        AppRoute.Feedback -> FeedbackRoute(backStack)
        is AppRoute.ReportKoraResponse -> FeedbackRoute(backStack, route.report)
        AppRoute.DeleteAccount -> DeleteAccountRoute(backStack)
        else -> ErrorState("Unknown account destination.")
    }
}

@Composable
private fun AppNavigationHost.BillingRoute(backStack: MutableList<NavKey>) {
    val state by models.billing.state.collectAsState()
    KoraNetworkAvailabilityEffect(models.billing.region::refresh)
    LifecycleResumeEffect(models.billing) {
        models.billing.setBillingVisible(true)
        onPauseOrDispose { models.billing.setBillingVisible(false) }
    }
    BillingScreen(
        state,
        models.billing::canPurchase,
        { productId ->
            if (models.billing.beginPurchase(productId)) {
                platform.playBilling.launch(activity, productId)
            }
        },
        models.billing::requestManagement,
        models.billing::refresh,
        onBack = { backStack.popNavigationDestination() },
        independentServer = !LocalHostedCatalog.current,
    )
}

@Composable
private fun AppNavigationHost.AccountSettingsRoute(backStack: MutableList<NavKey>) {
    val viewModel = hiltViewModel<AccountSettingsViewModel>()
    val state by viewModel.state.collectAsState()
    val identityUnlinkGrant by platform.identityUnlinkGrant.collectAsState()
    LaunchedEffect(state.appleLinkUrl) {
        state.appleLinkUrl?.let { url ->
            platform.browserAuth.launch(activity, url)
            viewModel.consumeAppleLinkUrl()
        }
    }
    LaunchedEffect(state.appleIdentityUnlinkUrl) {
        state.appleIdentityUnlinkUrl?.let { url ->
            platform.browserAuth.launch(activity, url)
            viewModel.consumeAppleIdentityUnlinkUrl()
        }
    }
    LaunchedEffect(state.microsoftIdentityUnlinkTargetId) {
        state.microsoftIdentityUnlinkTargetId?.let { identityId ->
            platform.reauthorizeIdentityUnlinkWithMicrosoft(identityId)
            viewModel.consumeMicrosoftIdentityUnlinkRequest()
        }
    }
    LaunchedEffect(state.googleIdentityUnlinkTargetId) {
        state.googleIdentityUnlinkTargetId?.let { identityId ->
            platform.reauthorizeIdentityUnlinkWithGoogle(identityId)
            viewModel.consumeGoogleIdentityUnlinkRequest()
        }
    }
    LaunchedEffect(identityUnlinkGrant) {
        identityUnlinkGrant?.let { grant ->
            platform.clearIdentityUnlinkGrant()
            viewModel.completeAppleIdentityUnlink(grant)
        }
    }
    AccountSettingsScreen(
        state,
        accountSettingsActions(viewModel, backStack),
        onBack = { backStack.popNavigationDestination() },
        hostedProviders = BuildConfig.ENVIRONMENT != "community",
        providers =
            if (BuildConfig.ENVIRONMENT != "community") {
                AccountIdentityProvider.entries.toSet()
            } else {
                buildSet {
                    if (BuildConfig.ENTRA_CLIENT_ID.isNotBlank()) add(AccountIdentityProvider.MICROSOFT)
                    if (BuildConfig.GOOGLE_SIGN_IN_ENABLED) add(AccountIdentityProvider.GOOGLE)
                    if (activity.canUseAppleSignIn()) add(AccountIdentityProvider.APPLE)
                }
            },
        about =
            AccountAboutInfo(
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE.toLong(),
                environmentLabel = platform.environment.name.takeUnless { it == "production" },
                reviewAvailable = BuildConfig.ENVIRONMENT != "community",
            ),
    )
}

private fun AppNavigationHost.accountSettingsActions(
    viewModel: AccountSettingsViewModel,
    backStack: MutableList<NavKey>,
) = AccountSettingsActions(
    refreshAccount = viewModel::refresh,
    refreshWorkspace = viewModel::refreshWorkspace,
    linkApple = { beginAppleLink(viewModel) },
    linkMicrosoft = { beginMicrosoftLink(viewModel) },
    linkGoogle = { beginGoogleLink(viewModel) },
    unlinkIdentity = { identityId, verificationIdentityId ->
        viewModel.beginIdentityUnlink(identityId, verificationIdentityId, platform.environment.mobileCallbackUrl)
    },
    changeBillingEmail = viewModel::updateBillingEmail,
    saveBillingEmail = viewModel::saveBillingContact,
    savePreferences = { preferences ->
        if (preferences.dueRemindersPushEnabled) platform.requestNotificationPermission()
        viewModel.updatePreferences(preferences)
    },
    openBilling = { backStack.add(AppRoute.Billing) },
    openMicrosoftTodo = { backStack.add(AppRoute.Integrations) },
    openFeedback = { backStack.add(AppRoute.Feedback) },
    openDeleteAccount = { backStack.add(AppRoute.DeleteAccount) },
    signOut = platform.logout,
    retryOperation = { retryAccountSettingsOperation(viewModel) },
    dismissFeedback = viewModel::consumeOperationFeedback,
    openPrivacy = BuildConfig.PRIVACY_URL.takeIf { it.isNotBlank() }?.let { url -> { platform.browserAuth.launch(activity, url) } },
    openSupport = BuildConfig.SUPPORT_URL.takeIf { it.isNotBlank() }?.let { url -> { platform.browserAuth.launch(activity, url) } },
    openPlayReview = platform.openPlayListing,
)

private fun AppNavigationHost.retryAccountSettingsOperation(viewModel: AccountSettingsViewModel) {
    when (val retry = viewModel.state.value.retryAction) {
        is AccountSettingsRetryAction.LinkProvider ->
            when (retry.provider) {
                AccountIdentityProvider.APPLE -> beginAppleLink(viewModel)
                AccountIdentityProvider.MICROSOFT -> beginMicrosoftLink(viewModel)
                AccountIdentityProvider.GOOGLE -> beginGoogleLink(viewModel)
            }
        else -> viewModel.retryOperation()
    }
}

private fun AppNavigationHost.beginAppleLink(viewModel: AccountSettingsViewModel) {
    if (viewModel.beginProviderLink(AccountIdentityProvider.APPLE)) {
        viewModel.requestAppleLink(platform.environment.mobileCallbackUrl)
    }
}

private fun AppNavigationHost.beginMicrosoftLink(viewModel: AccountSettingsViewModel) {
    if (viewModel.beginProviderLink(AccountIdentityProvider.MICROSOFT)) platform.linkMicrosoft()
}

private fun AppNavigationHost.beginGoogleLink(viewModel: AccountSettingsViewModel) {
    if (viewModel.beginProviderLink(AccountIdentityProvider.GOOGLE)) platform.linkGoogle()
}

@Composable
private fun AppNavigationHost.FeedbackRoute(
    backStack: MutableList<NavKey>,
    report: com.johnsontech.kanbantasker.core.model.KoraResponseReport? = null,
) {
    val viewModel = hiltViewModel<FeedbackViewModel>()
    val state by viewModel.state.collectAsState()
    LaunchedEffect(report?.key) {
        viewModel.onAction(
            com.johnsontech.kanbantasker.feature.account.FeedbackAction
                .Open(BuildConfig.VERSION_NAME, report),
        )
    }
    FeedbackScreen(
        state = state,
        onBack = { backStack.popNavigationDestination() },
        onViewPlans = { backStack.add(AppRoute.Billing) },
        onAction = viewModel::onAction,
    )
}

@Composable
private fun AppNavigationHost.DeleteAccountRoute(backStack: MutableList<NavKey>) {
    val viewModel = hiltViewModel<DeleteAccountViewModel>()
    val state by viewModel.state.collectAsState()
    val appleGrant by platform.appleDeletionGrant.collectAsState()
    LaunchedEffect(state.completedDeletion) {
        state.completedDeletion?.let { result ->
            viewModel.consumeCompletedDeletion()
            platform.clearAppleDeletionGrant()
            platform.accountDeleted(result)
        }
    }
    LaunchedEffect(state.appleDeletionReauthorizationUrl) {
        state.appleDeletionReauthorizationUrl?.let { url ->
            platform.browserAuth.launch(activity, url)
            viewModel.consumeAppleDeletionReauthorizationUrl()
        }
    }
    DeleteAccountScreen(
        state = state,
        appleReauthorizationReady = appleGrant != null,
        onLoad = viewModel::load,
        onBack = { backStack.popNavigationDestination() },
        onConfirmationChange = viewModel::updateConfirmation,
        onDelete = { viewModel.requestDelete(appleGrant) },
        onAppleReauthorize =
            if (activity.canUseAppleSignIn()) {
                {
                    platform.clearAppleDeletionGrant()
                    viewModel.requestAppleDeletionReauthorization(platform.environment.mobileCallbackUrl)
                }
            } else {
                null
            },
        onRetry = { viewModel.retry(platform.environment.mobileCallbackUrl, appleGrant) },
        onViewPlans = { backStack.add(AppRoute.Billing) },
        onOpenSubscriptionManagement = { platform.browserAuth.launch(activity, it) },
        onDismissFeedback = viewModel::consumeOperationFeedback,
    )
}
