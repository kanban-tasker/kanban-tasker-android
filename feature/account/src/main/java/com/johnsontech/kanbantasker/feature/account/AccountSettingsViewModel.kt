package com.johnsontech.kanbantasker.feature.account

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.domain.NotificationsRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.NotificationPreferences
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.UserIdentity
import com.johnsontech.kanbantasker.core.model.Workspace
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AccountSettingsUiState(
    val user: AuthUser? = null,
    val identities: List<UserIdentity> = emptyList(),
    val preferences: NotificationPreferences? = null,
    val selectedWorkspace: Workspace? = null,
    val billingEmailDraft: String = "",
    val billingEmailDirty: Boolean = false,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val refreshingWorkspace: Boolean = false,
    val identityOperationId: Int? = null,
    val savingBillingContact: Boolean = false,
    val savingPreferences: Boolean = false,
    val operationFeedback: AccountOperationFeedback? = null,
    val appleLinkUrl: String? = null,
    val appleIdentityUnlinkUrl: String? = null,
    val microsoftIdentityUnlinkTargetId: Int? = null,
    val googleIdentityUnlinkTargetId: Int? = null,
    val providerLinkInProgress: AccountIdentityProvider? = null,
    val retryAction: AccountSettingsRetryAction? = null,
) {
    val verifiedBillingEmails: List<String>
        get() =
            identities
                .asSequence()
                .filter(UserIdentity::emailVerified)
                .mapNotNull(UserIdentity::email)
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinctBy { it.lowercase() }
                .sortedBy { it.lowercase() }
                .toList()
    val billingEmailIsVerified: Boolean
        get() = verifiedBillingEmails.any { it.equals(billingEmailDraft, ignoreCase = true) }
    val canSaveBillingContact: Boolean
        get() = billingEmailDirty && billingEmailIsVerified && !savingBillingContact
}

sealed interface AccountSettingsRetryAction {
    data object RefreshAccount : AccountSettingsRetryAction

    data object RefreshWorkspace : AccountSettingsRetryAction

    data object SaveBillingContact : AccountSettingsRetryAction

    data class SavePreferences(
        val value: NotificationPreferences,
    ) : AccountSettingsRetryAction

    data class UnlinkIdentity(
        val identityId: Int,
    ) : AccountSettingsRetryAction

    data class LinkProvider(
        val provider: AccountIdentityProvider,
    ) : AccountSettingsRetryAction
}

@HiltViewModel
@Suppress("LongParameterList", "TooManyFunctions")
class AccountSettingsViewModel
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
        private val accountRepository: AccountRepository,
        private val billingRepository: BillingRepository,
        private val notificationsRepository: NotificationsRepository,
        private val workspaceRepository: WorkspaceRepository,
        private val flowCoordinator: AccountFlowCoordinator,
        private val savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(AccountSettingsUiState())
        val state: StateFlow<AccountSettingsUiState> = mutableState.asStateFlow()
        private var loadedAccountId: Int? = null

        init {
            observeWorkspaceContext()
            observeSession()
            observeAccountFlows()
        }

        fun refresh() {
            val context = authenticatedContext() ?: return
            if (!beginRefresh()) return
            viewModelScope.launch {
                loadAccountAndAccess(context)
            }
        }

        private fun beginRefresh(): Boolean {
            if (mutableState.value.refreshing) return false
            mutableState.value = mutableState.value.copy(refreshing = true)
            return true
        }

        private suspend fun loadAccountAndAccess(context: AccountContext) {
            val userResult = accountRepository.currentUser()
            val identitiesResult = accountRepository.identities()
            val preferencesResult = notificationsRepository.preferences()
            val billingResult = billingRepository.refresh()
            if (!context.isCurrent()) return
            applyRefreshResults(
                userResult = userResult,
                identitiesResult = identitiesResult,
                preferencesResult = preferencesResult,
                billingResult = billingResult,
                announceSuccess = true,
            )
        }

        private suspend fun loadAccount(context: AccountContext) {
            val userResult = accountRepository.currentUser()
            val identitiesResult = accountRepository.identities()
            val preferencesResult = notificationsRepository.preferences()
            if (!context.isCurrent()) return
            applyRefreshResults(
                userResult = userResult,
                identitiesResult = identitiesResult,
                preferencesResult = preferencesResult,
                billingResult = null,
                announceSuccess = false,
            )
        }

        private fun applyRefreshResults(
            userResult: Outcome<AuthUser>,
            identitiesResult: Outcome<List<UserIdentity>>,
            preferencesResult: Outcome<NotificationPreferences>,
            billingResult: Outcome<*>?,
            announceSuccess: Boolean,
        ) {
            val user = userResult.successValue()
            val current = mutableState.value
            val accountFailure =
                listOf(userResult, identitiesResult, preferencesResult)
                    .firstNotNullOfOrNull { outcome -> outcome.failureError() }
            val billingFailure = billingResult?.failureError()
            val resolvingRefreshFailure = current.retryAction == AccountSettingsRetryAction.RefreshAccount
            val billingEmail = refreshedBillingEmail(current, user)
            savedStateHandle[BILLING_EMAIL_KEY] = billingEmail
            mutableState.value =
                current.copy(
                    user = user ?: current.user,
                    identities = identitiesResult.successValue() ?: user?.identities ?: current.identities,
                    preferences = preferencesResult.successValue() ?: current.preferences,
                    billingEmailDraft = billingEmail,
                    loading = false,
                    refreshing = false,
                    operationFeedback = refreshFeedback(accountFailure, billingFailure, announceSuccess, current),
                    retryAction =
                        if (accountFailure == null && billingFailure == null) {
                            current.retryAction.takeUnless { resolvingRefreshFailure }
                        } else {
                            AccountSettingsRetryAction.RefreshAccount
                        },
                )
        }

        private fun refreshFeedback(
            accountFailure: AppError?,
            billingFailure: AppError?,
            announceSuccess: Boolean,
            current: AccountSettingsUiState,
        ): AccountOperationFeedback? =
            accountFailure?.let { accountRefreshFailure(it, billingFailure, announceSuccess) }
                ?: successfulAccountRefreshFeedback(billingFailure, announceSuccess, current)

        private fun accountRefreshFailure(
            accountFailure: AppError,
            billingFailure: AppError?,
            announceSuccess: Boolean,
        ): AccountOperationFeedback =
            if (billingFailure == null && announceSuccess) {
                AccountOperationFeedback.PartialFailure(
                    "Subscription and access refreshed, but some account details could not be refreshed.",
                    accountFailure,
                )
            } else {
                AccountOperationFeedback.Failure(accountFailure)
            }

        private fun successfulAccountRefreshFeedback(
            billingFailure: AppError?,
            announceSuccess: Boolean,
            current: AccountSettingsUiState,
        ): AccountOperationFeedback? =
            when {
                billingFailure != null ->
                    AccountOperationFeedback.PartialFailure(
                        "Account details refreshed, but subscription and access could not be verified.",
                        billingFailure,
                    )
                announceSuccess -> AccountOperationFeedback.Success("Account and access refreshed.")
                else -> current.operationFeedback
            }

        private fun refreshedBillingEmail(
            current: AccountSettingsUiState,
            user: AuthUser?,
        ): String = if (current.billingEmailDirty) current.billingEmailDraft else user?.billingEmail.orEmpty()

        fun refreshWorkspace() {
            val context = authenticatedContext() ?: return
            if (mutableState.value.refreshingWorkspace) return
            mutableState.value =
                mutableState.value.copy(
                    refreshingWorkspace = true,
                    operationFeedback = null,
                    retryAction = null,
                )
            viewModelScope.launch {
                when (val result = workspaceRepository.refresh()) {
                    is Outcome.Success ->
                        if (context.isCurrent()) {
                            mutableState.value =
                                mutableState.value.copy(
                                    refreshingWorkspace = false,
                                    operationFeedback = AccountOperationFeedback.Success("Workspace refreshed."),
                                    retryAction = null,
                                )
                        }
                    is Outcome.Failure ->
                        if (context.isCurrent()) {
                            fail(
                                error = result.error,
                                retryAction = AccountSettingsRetryAction.RefreshWorkspace,
                            ) { copy(refreshingWorkspace = false) }
                        }
                }
            }
        }

        fun updateBillingEmail(value: String) {
            val canonical = mutableState.value.verifiedBillingEmails.firstOrNull { it.equals(value, ignoreCase = true) } ?: return
            savedStateHandle[BILLING_EMAIL_KEY] = canonical
            mutableState.value =
                mutableState.value.copy(
                    billingEmailDraft = canonical,
                    billingEmailDirty =
                        !canonical.equals(
                            mutableState.value.user
                                ?.billingEmail
                                .orEmpty(),
                            ignoreCase = true,
                        ),
                )
        }

        fun saveBillingContact() {
            val context = authenticatedContext() ?: return
            val current = mutableState.value
            if (!current.billingEmailIsVerified) {
                fail(AppError.Validation("Choose a verified email from a linked sign-in method."))
                return
            }
            if (!current.canSaveBillingContact) return
            mutableState.value =
                current.copy(
                    savingBillingContact = true,
                    operationFeedback = null,
                    retryAction = null,
                )
            viewModelScope.launch {
                when (val result = accountRepository.updateBillingContact(current.billingEmailDraft.trim())) {
                    is Outcome.Success ->
                        if (context.isCurrent()) {
                            mutableState.value =
                                mutableState.value.copy(
                                    user = result.value,
                                    identities = result.value.identities,
                                    billingEmailDraft = result.value.billingEmail.orEmpty(),
                                    billingEmailDirty = false,
                                    savingBillingContact = false,
                                    operationFeedback = AccountOperationFeedback.Success("Billing contact saved."),
                                    retryAction = null,
                                )
                            savedStateHandle[BILLING_EMAIL_KEY] = result.value.billingEmail.orEmpty()
                        }
                    is Outcome.Failure ->
                        if (context.isCurrent()) {
                            fail(
                                error = result.error,
                                retryAction = AccountSettingsRetryAction.SaveBillingContact,
                            ) { copy(savingBillingContact = false) }
                        }
                }
            }
        }

        fun requestAppleLink(returnUrl: String) {
            val context = authenticatedContext() ?: return
            viewModelScope.launch {
                when (val result = accountRepository.appleLinkUrl(returnUrl)) {
                    is Outcome.Success ->
                        if (context.isCurrent()) mutableState.value = mutableState.value.copy(appleLinkUrl = result.value)
                    is Outcome.Failure ->
                        if (context.isCurrent()) {
                            fail(
                                result.error,
                                AccountSettingsRetryAction.LinkProvider(AccountIdentityProvider.APPLE),
                            ) { copy(providerLinkInProgress = null) }
                        }
                }
            }
        }

        fun consumeAppleLinkUrl() {
            mutableState.value =
                mutableState.value.copy(
                    appleLinkUrl = null,
                    providerLinkInProgress = null,
                )
        }

        fun beginProviderLink(provider: AccountIdentityProvider): Boolean {
            val current = mutableState.value
            if (current.providerLinkInProgress != null || current.identityOperationId != null) return false
            mutableState.value =
                current.copy(
                    providerLinkInProgress = provider,
                    operationFeedback = null,
                    retryAction = null,
                )
            return true
        }

        fun beginIdentityUnlink(
            identityId: Int,
            verificationIdentityId: Int,
            returnUrl: String,
        ) {
            val context = authenticatedContext() ?: return
            val current = mutableState.value
            val validationError = current.identityUnlinkValidationError(identityId, verificationIdentityId)
            if (validationError != null) {
                if (validationError.isNotEmpty()) fail(AppError.Validation(validationError))
                return
            }
            val verificationIdentity = requireNotNull(current.identities.singleOrNull { it.id == verificationIdentityId })
            mutableState.value =
                current.copy(
                    identityOperationId = identityId,
                    operationFeedback = null,
                    retryAction = null,
                )
            savedStateHandle[PENDING_UNLINK_IDENTITY_KEY] = identityId
            if (verificationIdentity.provider.equals("microsoft", ignoreCase = true)) {
                mutableState.value = mutableState.value.copy(microsoftIdentityUnlinkTargetId = identityId)
            } else if (verificationIdentity.provider.equals("google", ignoreCase = true)) {
                mutableState.value = mutableState.value.copy(googleIdentityUnlinkTargetId = identityId)
            } else {
                requestAppleIdentityUnlink(context, identityId, returnUrl)
            }
        }

        private fun AccountSettingsUiState.identityUnlinkValidationError(
            identityId: Int,
            verificationIdentityId: Int,
        ): String? =
            when {
                identities.size <= 1 -> "Link another sign-in method before removing this one."
                identityOperationId != null -> ""
                identities.none { it.id == verificationIdentityId } ->
                    "Select a linked sign-in method that will remain on the account."
                identityId == verificationIdentityId -> "Verify with a different linked sign-in method."
                else -> null
            }

        private fun requestAppleIdentityUnlink(
            context: AccountContext,
            identityId: Int,
            returnUrl: String,
        ) {
            viewModelScope.launch {
                when (val result = flowCoordinator.appleIdentityUnlinkUrl(identityId, returnUrl)) {
                    is Outcome.Success ->
                        if (context.isCurrent()) mutableState.value = mutableState.value.copy(appleIdentityUnlinkUrl = result.value)
                    is Outcome.Failure ->
                        if (context.isCurrent()) {
                            fail(
                                error = result.error,
                                retryAction = null,
                            ) { copy(identityOperationId = null) }
                        }
                }
            }
        }

        fun consumeMicrosoftIdentityUnlinkRequest() {
            mutableState.value = mutableState.value.copy(microsoftIdentityUnlinkTargetId = null)
        }

        fun consumeGoogleIdentityUnlinkRequest() {
            mutableState.value = mutableState.value.copy(googleIdentityUnlinkTargetId = null)
        }

        fun consumeAppleIdentityUnlinkUrl() {
            mutableState.value = mutableState.value.copy(appleIdentityUnlinkUrl = null)
        }

        fun completeAppleIdentityUnlink(reauthorizationGrant: String) {
            val identityId = savedStateHandle.get<Int>(PENDING_UNLINK_IDENTITY_KEY) ?: return
            viewModelScope.launch { flowCoordinator.completeAppleIdentityUnlink(identityId, reauthorizationGrant) }
        }

        fun updatePreferences(value: NotificationPreferences) {
            val context = authenticatedContext() ?: return
            if (mutableState.value.savingPreferences) return
            mutableState.value =
                mutableState.value.copy(
                    savingPreferences = true,
                    operationFeedback = null,
                    retryAction = null,
                )
            viewModelScope.launch {
                when (val result = notificationsRepository.updatePreferences(value)) {
                    is Outcome.Success ->
                        if (context.isCurrent()) {
                            mutableState.value =
                                mutableState.value.copy(
                                    preferences = result.value,
                                    savingPreferences = false,
                                    operationFeedback = AccountOperationFeedback.Success("Notification preferences saved."),
                                    retryAction = null,
                                )
                        }
                    is Outcome.Failure ->
                        if (context.isCurrent()) {
                            fail(
                                error = result.error,
                                retryAction = AccountSettingsRetryAction.SavePreferences(value),
                            ) { copy(savingPreferences = false) }
                        }
                }
            }
        }

        fun consumeOperationFeedback() {
            mutableState.value = mutableState.value.copy(operationFeedback = null, retryAction = null)
        }

        fun retryOperation() {
            when (val retry = mutableState.value.retryAction) {
                AccountSettingsRetryAction.RefreshAccount -> refresh()
                AccountSettingsRetryAction.RefreshWorkspace -> refreshWorkspace()
                AccountSettingsRetryAction.SaveBillingContact -> saveBillingContact()
                is AccountSettingsRetryAction.SavePreferences -> updatePreferences(retry.value)
                is AccountSettingsRetryAction.UnlinkIdentity -> Unit
                is AccountSettingsRetryAction.LinkProvider, null -> Unit
            }
        }

        private fun observeSession() {
            viewModelScope.launch {
                sessionRepository.state.collect { session ->
                    when (session) {
                        is SessionState.Authenticated -> onAuthenticated(session.user)
                        SessionState.SignedOut -> clearAccount()
                        is SessionState.Locked ->
                            session.user?.let { user ->
                                mutableState.value = mutableState.value.copy(user = user, loading = false)
                            }
                        SessionState.Restoring -> Unit
                    }
                }
            }
        }

        private fun onAuthenticated(user: AuthUser) {
            if (loadedAccountId == user.id) {
                mutableState.value = mutableState.value.copy(user = user, identities = user.identities)
                return
            }
            val current = mutableState.value
            val restoreDraft = savedStateHandle.get<Int>(ACCOUNT_ID_KEY) == user.id
            val billingEmail =
                savedStateHandle
                    .get<String>(BILLING_EMAIL_KEY)
                    ?.takeIf { restoreDraft }
                    ?: user.billingEmail.orEmpty()
            loadedAccountId = user.id
            savedStateHandle[ACCOUNT_ID_KEY] = user.id
            savedStateHandle[BILLING_EMAIL_KEY] = billingEmail
            mutableState.value =
                AccountSettingsUiState(
                    user = user,
                    identities = user.identities,
                    selectedWorkspace = current.selectedWorkspace,
                    billingEmailDraft = billingEmail,
                    billingEmailDirty = billingEmail != user.billingEmail.orEmpty(),
                    loading = false,
                )
            val context = authenticatedContext() ?: return
            if (!beginRefresh()) return
            viewModelScope.launch { loadAccount(context) }
        }

        private fun clearAccount() {
            loadedAccountId = null
            savedStateHandle.remove<Int>(ACCOUNT_ID_KEY)
            savedStateHandle.remove<String>(BILLING_EMAIL_KEY)
            savedStateHandle.remove<Int>(PENDING_UNLINK_IDENTITY_KEY)
            mutableState.value = AccountSettingsUiState(loading = false)
        }

        private fun observeWorkspaceContext() {
            viewModelScope.launch {
                combine(workspaceRepository.workspaces, workspaceRepository.selectedWorkspaceId) { workspaces, selectedId ->
                    workspaces.firstOrNull { it.id == selectedId }
                }.collect { selected ->
                    mutableState.value = mutableState.value.copy(selectedWorkspace = selected)
                }
            }
        }

        private fun observeAccountFlows() {
            viewModelScope.launch {
                flowCoordinator.result.collect { event ->
                    event?.takeIf { it.isCurrent() }?.let(::handleAccountFlowEvent)
                }
            }
        }

        private fun handleAccountFlowEvent(event: AccountFlowEvent) {
            when (val result = event.result) {
                is AccountFlowResult.IdentityLinked -> handleIdentityLinked(result)
                is AccountFlowResult.IdentityLinkFailed ->
                    fail(
                        error = result.error,
                        retryAction = AccountSettingsRetryAction.LinkProvider(result.provider),
                    ) { copy(providerLinkInProgress = null) }
                is AccountFlowResult.IdentityLinkCanceled ->
                    mutableState.value =
                        mutableState.value.copy(
                            providerLinkInProgress = null,
                            operationFeedback = null,
                            retryAction = null,
                        )
                AccountFlowResult.IdentityUnlinked -> handleIdentityUnlinked()
                is AccountFlowResult.IdentityUnlinkFailed -> handleIdentityUnlinkFailed(result.error)
                AccountFlowResult.IdentityUnlinkCanceled -> settleIdentityUnlink()
                is AccountFlowResult.DeletionReauthorizationFailed -> return
            }
            flowCoordinator.consume(event)
        }

        private fun handleIdentityLinked(result: AccountFlowResult.IdentityLinked) {
            mutableState.value =
                mutableState.value.copy(
                    operationFeedback = AccountOperationFeedback.Success(result.successMessage()),
                    providerLinkInProgress = null,
                    retryAction = null,
                )
            refreshAccountAfterFlow()
        }

        private fun handleIdentityUnlinked() {
            settleIdentityUnlink()
            refreshAccountAfterFlow()
        }

        private fun handleIdentityUnlinkFailed(error: AppError) {
            savedStateHandle.remove<Int>(PENDING_UNLINK_IDENTITY_KEY)
            fail(error) { settledIdentityUnlinkState() }
        }

        private fun settleIdentityUnlink() {
            savedStateHandle.remove<Int>(PENDING_UNLINK_IDENTITY_KEY)
            mutableState.value = mutableState.value.settledIdentityUnlinkState()
        }

        private fun AccountSettingsUiState.settledIdentityUnlinkState(): AccountSettingsUiState =
            copy(
                identityOperationId = null,
                appleIdentityUnlinkUrl = null,
                microsoftIdentityUnlinkTargetId = null,
                googleIdentityUnlinkTargetId = null,
                operationFeedback = null,
                retryAction = null,
            )

        private fun refreshAccountAfterFlow() {
            val context = authenticatedContext()
            if (context != null && beginRefresh()) viewModelScope.launch { loadAccount(context) }
        }

        private fun AccountFlowEvent.isCurrent(): Boolean {
            val session = sessionRepository.state.value as? SessionState.Authenticated ?: return false
            return session.user.id == accountId && sessionRepository.generation == sessionGeneration
        }

        private fun AccountFlowResult.IdentityLinked.successMessage(): String =
            if (result == com.johnsontech.kanbantasker.core.model.IdentityLinkResult.ALREADY_LINKED) {
                "${provider.displayName} sign-in is already linked."
            } else {
                "${provider.displayName} sign-in method linked."
            }

        private fun fail(
            error: AppError,
            retryAction: AccountSettingsRetryAction? = null,
            settleMutation: AccountSettingsUiState.() -> AccountSettingsUiState = { this },
        ) {
            val settled = mutableState.value.settleMutation()
            mutableState.value =
                settled.copy(
                    loading = false,
                    refreshing = false,
                    operationFeedback = AccountOperationFeedback.Failure(error),
                    retryAction = retryAction,
                )
        }

        private fun authenticatedContext(): AccountContext? {
            val session = sessionRepository.state.value as? SessionState.Authenticated ?: return null
            return AccountContext(session.user.id, sessionRepository.generation)
        }

        private fun AccountContext.isCurrent(): Boolean {
            val session = sessionRepository.state.value as? SessionState.Authenticated ?: return false
            return session.user.id == accountId && sessionRepository.generation == generation
        }

        private data class AccountContext(
            val accountId: Int,
            val generation: Long,
        )

        private companion object {
            const val ACCOUNT_ID_KEY = "account-settings.account-id"
            const val BILLING_EMAIL_KEY = "account-settings.billing-email"
            const val PENDING_UNLINK_IDENTITY_KEY = "account-settings.pending-unlink-identity"
        }
    }

private fun <T> Outcome<T>.successValue(): T? = (this as? Outcome.Success<T>)?.value

private fun Outcome<*>.failureError(): AppError? = (this as? Outcome.Failure)?.error
