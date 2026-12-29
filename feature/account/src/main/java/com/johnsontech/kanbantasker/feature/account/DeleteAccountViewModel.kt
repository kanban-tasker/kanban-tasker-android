package com.johnsontech.kanbantasker.feature.account

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRepository
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import com.johnsontech.kanbantasker.core.model.AccountDeletionStart
import com.johnsontech.kanbantasker.core.model.AccountDeletionSummary
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.UserIdentity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DeleteAccountUiState(
    val user: AuthUser? = null,
    val identities: List<UserIdentity> = emptyList(),
    val summary: AccountDeletionSummary? = null,
    val loading: Boolean = false,
    val deleting: Boolean = false,
    val operationFeedback: AccountOperationFeedback? = null,
    val appleDeletionReauthorizationUrl: String? = null,
    val completedDeletion: AccountDeletionResult? = null,
    val confirmation: String = "",
    val retryAction: DeleteAccountRetryAction? = null,
)

enum class DeleteAccountRetryAction {
    LOAD,
    REAUTHORIZE_APPLE,
    DELETE,
}

private const val ACCOUNT_ID_KEY = "delete-account.account-id"
private const val CONFIRMATION_KEY = "delete-account.confirmation"

@HiltViewModel
class DeleteAccountViewModel
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
        private val accountRepository: AccountRepository,
        private val flowCoordinator: AccountFlowCoordinator,
        private val savedStateHandle: SavedStateHandle,
        private val deletion: AccountDeletionRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(DeleteAccountUiState())
        val state: StateFlow<DeleteAccountUiState> = mutableState.asStateFlow()

        init {
            observeSession()
            observeAccountFlows()
        }

        fun load() {
            val context = sessionRepository.authenticatedContext() ?: return
            val starting = mutableState.value
            if (starting.loading || (starting.summary != null && starting.user != null)) return
            mutableState.value = starting.copy(loading = true)
            viewModelScope.launch {
                val userResult = accountRepository.currentUser()
                val summaryResult = accountRepository.deletionSummary()
                if (!context.isCurrent(sessionRepository)) return@launch
                mutableState.value = resolveDeleteAccountLoadState(mutableState.value, userResult, summaryResult)
            }
        }

        fun updateConfirmation(value: String) {
            savedStateHandle[CONFIRMATION_KEY] = value
            mutableState.value = mutableState.value.copy(confirmation = value)
        }

        fun requestDelete(appleGrant: String?) {
            val current = mutableState.value
            val requiresAppleChoice =
                current.identities.any { it.provider.equals("apple", true) } && appleGrant == null
            if (requiresAppleChoice) {
                mutableState.value =
                    current.withFailure(
                        AppError.Validation("Fresh Apple authorization is required before account deletion."),
                        DeleteAccountRetryAction.REAUTHORIZE_APPLE,
                    )
                return
            }
            deleteAccount(current.confirmation, appleGrant)
        }

        fun requestAppleDeletionReauthorization(returnUrl: String) {
            val context = sessionRepository.authenticatedContext() ?: return
            mutableState.value = mutableState.value.copy(operationFeedback = null, retryAction = null)
            viewModelScope.launch {
                when (val result = accountRepository.appleDeletionReauthorizationUrl(returnUrl)) {
                    is Outcome.Success ->
                        if (context.isCurrent(sessionRepository)) {
                            mutableState.value =
                                mutableState.value.copy(
                                    appleDeletionReauthorizationUrl = result.value,
                                    retryAction = null,
                                )
                        }
                    is Outcome.Failure ->
                        if (context.isCurrent(sessionRepository)) {
                            mutableState.value =
                                mutableState.value.withFailure(
                                    result.error,
                                    DeleteAccountRetryAction.REAUTHORIZE_APPLE,
                                )
                        }
                }
            }
        }

        fun consumeAppleDeletionReauthorizationUrl() {
            mutableState.value = mutableState.value.copy(appleDeletionReauthorizationUrl = null)
        }

        private fun deleteAccount(
            confirmation: String,
            appleGrant: String?,
        ) {
            val context = sessionRepository.authenticatedContext() ?: return
            if (mutableState.value.deleting) return
            mutableState.value =
                mutableState.value.copy(
                    deleting = true,
                    operationFeedback = null,
                    retryAction = null,
                )
            viewModelScope.launch {
                when (val result = deletion.begin(confirmation, appleGrant)) {
                    is Outcome.Success ->
                        if (context.isCurrent(sessionRepository)) {
                            val legacy = result.value as? AccountDeletionStart.LegacyCompleted
                            if (legacy?.result?.deleted == true) {
                                mutableState.value =
                                    mutableState.value.copy(
                                        deleting = false,
                                        completedDeletion = legacy.result,
                                        retryAction = null,
                                    )
                            } else {
                                mutableState.value =
                                    mutableState.value.copy(
                                        deleting = false,
                                        operationFeedback =
                                            AccountOperationFeedback.Success(
                                                "Deletion accepted. Completion is checked in account recovery.",
                                            ),
                                        retryAction = null,
                                    )
                            }
                        }
                    is Outcome.Failure ->
                        if (context.isCurrent(sessionRepository)) {
                            mutableState.value =
                                mutableState.value.withFailure(result.error, DeleteAccountRetryAction.DELETE)
                        }
                }
            }
        }

        fun retry(
            returnUrl: String,
            appleGrant: String?,
        ) {
            when (mutableState.value.retryAction) {
                DeleteAccountRetryAction.LOAD -> load()
                DeleteAccountRetryAction.REAUTHORIZE_APPLE -> requestAppleDeletionReauthorization(returnUrl)
                DeleteAccountRetryAction.DELETE -> deleteAccount(mutableState.value.confirmation, appleGrant)
                null -> Unit
            }
        }

        fun consumeCompletedDeletion() {
            mutableState.value = mutableState.value.copy(completedDeletion = null)
        }

        fun consumeOperationFeedback() {
            mutableState.value = mutableState.value.copy(operationFeedback = null, retryAction = null)
        }

        private fun observeSession() {
            viewModelScope.launch {
                sessionRepository.state.collect { session ->
                    when (session) {
                        is SessionState.Authenticated -> {
                            val current = mutableState.value
                            if (current.user?.id != session.user.id) {
                                val restore = savedStateHandle.get<Int>(ACCOUNT_ID_KEY) == session.user.id
                                val confirmation =
                                    savedStateHandle
                                        .get<String>(CONFIRMATION_KEY)
                                        .orEmpty()
                                        .takeIf { restore }
                                        .orEmpty()
                                savedStateHandle[ACCOUNT_ID_KEY] = session.user.id
                                savedStateHandle[CONFIRMATION_KEY] = confirmation
                                mutableState.value =
                                    DeleteAccountUiState(
                                        user = session.user,
                                        identities = session.user.identities,
                                        confirmation = confirmation,
                                    )
                            }
                        }
                        SessionState.SignedOut -> {
                            savedStateHandle.clearDeleteAccountState()
                            mutableState.value = DeleteAccountUiState()
                        }
                        is SessionState.Locked -> Unit
                        SessionState.Restoring -> Unit
                    }
                }
            }
        }

        private fun observeAccountFlows() {
            viewModelScope.launch {
                flowCoordinator.result.collect { event ->
                    if (event == null || !event.isCurrent(sessionRepository)) return@collect
                    val result = event.result
                    if (result is AccountFlowResult.DeletionReauthorizationFailed) {
                        mutableState.value =
                            mutableState.value.withFailure(
                                result.error,
                                DeleteAccountRetryAction.REAUTHORIZE_APPLE,
                            )
                        flowCoordinator.consume(event)
                    }
                }
            }
        }
    }

private fun resolveDeleteAccountLoadState(
    current: DeleteAccountUiState,
    userResult: Outcome<AuthUser>,
    summaryResult: Outcome<AccountDeletionSummary>,
): DeleteAccountUiState {
    val user = (userResult as? Outcome.Success)?.value
    val error =
        (userResult as? Outcome.Failure)?.error
            ?: (summaryResult as? Outcome.Failure)?.error
    val resolvingLoadFailure = current.retryAction == DeleteAccountRetryAction.LOAD
    return current.copy(
        user = user ?: current.user,
        identities = user?.identities ?: current.identities,
        summary = (summaryResult as? Outcome.Success)?.value ?: current.summary,
        loading = false,
        operationFeedback =
            error?.let(AccountOperationFeedback::Failure)
                ?: current.operationFeedback.takeUnless { resolvingLoadFailure },
        retryAction = if (error == null) null else DeleteAccountRetryAction.LOAD,
    )
}

private fun DeleteAccountUiState.withFailure(
    error: AppError,
    retryAction: DeleteAccountRetryAction,
) = copy(
    loading = false,
    deleting = false,
    operationFeedback = AccountOperationFeedback.Failure(error),
    retryAction = retryAction,
)

private fun SessionRepository.authenticatedContext(): DeleteAccountContext? {
    val session = state.value as? SessionState.Authenticated ?: return null
    return DeleteAccountContext(session.user.id, generation)
}

private fun DeleteAccountContext.isCurrent(sessionRepository: SessionRepository): Boolean {
    val session = sessionRepository.state.value as? SessionState.Authenticated ?: return false
    return session.user.id == accountId && sessionRepository.generation == generation
}

private fun AccountFlowEvent.isCurrent(sessionRepository: SessionRepository): Boolean {
    val session = sessionRepository.state.value as? SessionState.Authenticated ?: return false
    return session.user.id == accountId && sessionRepository.generation == sessionGeneration
}

private data class DeleteAccountContext(
    val accountId: Int,
    val generation: Long,
)

private fun SavedStateHandle.clearDeleteAccountState() {
    remove<Int>(ACCOUNT_ID_KEY)
    remove<String>(CONFIRMATION_KEY)
}
