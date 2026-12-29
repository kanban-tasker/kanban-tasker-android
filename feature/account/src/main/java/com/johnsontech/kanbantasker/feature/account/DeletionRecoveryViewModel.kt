package com.johnsontech.kanbantasker.feature.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRepository
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccountDeletionOperation
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import com.johnsontech.kanbantasker.core.model.AccountDeletionState
import com.johnsontech.kanbantasker.core.model.SessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DeletionRecoveryUiState(
    val recovery: AccountDeletionRecovery? = null,
    val operation: AccountDeletionOperation? = null,
    val signedIn: Boolean = false,
    val busy: Boolean = false,
    val error: AppError? = null,
    val authorizationUrl: String? = null,
    val completed: AccountDeletionResult? = null,
)

@HiltViewModel
class DeletionRecoveryViewModel
    @Inject
    constructor(
        private val repository: AccountDeletionRepository,
        private val accounts: AccountRepository,
        private val sessions: SessionRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(DeletionRecoveryUiState())
        val state = mutableState.asStateFlow()
        private var job: Job? = null
        private var cleanupJob: Job? = null
        private var generation = 0L

        init {
            viewModelScope.launch {
                sessions.state.collect { session ->
                    generation++
                    job?.cancel()
                    mutableState.value = DeletionRecoveryUiState(signedIn = session is SessionState.Authenticated)
                    if (session is SessionState.Authenticated || session is SessionState.SignedOut) recover()
                }
            }
            viewModelScope.launch {
                repository.recoveryUpdates.collect {
                    if (mutableState.value.recovery != null) return@collect
                    job?.cancelAndJoin()
                    recover()
                }
            }
        }

        fun recover() {
            if (job?.isActive == true) return
            val owner = generation
            job =
                viewModelScope.launch {
                    try {
                        runCatching { loadAndPoll(owner) }.onFailure { exception ->
                            if (exception is CancellationException) throw exception
                            if (owner == generation) {
                                mutableState.value =
                                    mutableState.value.copy(
                                        error =
                                            AppError.Storage(
                                                "Deletion recovery could not be read. Keep this installation and contact support.",
                                            ),
                                    )
                            }
                        }
                    } finally {
                        if (owner == generation) mutableState.value = mutableState.value.copy(busy = false)
                    }
                }
        }

        private suspend fun loadAndPoll(owner: Long) {
            val saved = repository.recovery()
            if (owner != generation) return
            mutableState.value = mutableState.value.copy(recovery = saved, busy = true, error = null)
            if (saved?.completion?.deleted == true) {
                finishConfirmedCleanup(saved)
                return
            }
            val remaining = (saved?.retryAtMillis ?: 0) - System.currentTimeMillis()
            if (remaining > 0) delay(remaining)
            if (publish(initialStatus(saved), owner)) poll(owner)
        }

        private suspend fun initialStatus(saved: AccountDeletionRecovery?): Outcome<AccountDeletionOperation?> {
            val receipt = if (saved?.statusReceipt != null) repository.status(saved) else null
            if (!mutableState.value.signedIn) return receipt ?: Outcome.Success(null)
            if (receipt is Outcome.Failure) return receipt
            if (receipt is Outcome.Success && receipt.value.state != AccountDeletionState.PENDING) return receipt
            val current = repository.current()
            return if (isAuthenticationFailure(current)) receipt ?: current else current
        }

        private fun isAuthenticationFailure(result: Outcome<*>): Boolean =
            result is Outcome.Failure && result.error is AppError.Authentication

        private suspend fun poll(owner: Long) {
            var waited = 0L
            repeat(MAX_POLLS) {
                val operation = mutableState.value.operation ?: return
                val wait = operation.retryAfterMillis.coerceAtLeast(MIN_POLL_MILLIS)
                if (operation.state != AccountDeletionState.PENDING || waited + wait > MAX_POLL_DURATION_MILLIS) return
                waited += wait
                delay(wait)
                val saved = repository.recovery() ?: return
                if (!publish(repository.status(saved), owner)) return
            }
        }

        private suspend fun publish(
            result: Outcome<AccountDeletionOperation?>,
            owner: Long,
        ): Boolean {
            if (owner != generation) return false
            return when (result) {
                is Outcome.Failure -> {
                    val saved = repository.recovery()
                    if (owner == generation) mutableState.value = mutableState.value.copy(error = result.error, recovery = saved)
                    false
                }
                is Outcome.Success -> accept(result.value, owner)
            }
        }

        private suspend fun accept(
            operation: AccountDeletionOperation?,
            owner: Long,
        ): Boolean {
            if (operation == null) {
                if (mutableState.value.recovery !=
                    null
                ) {
                    mutableState.value =
                        mutableState.value.copy(
                            error =
                                AppError.Conflict(
                                    "The original request is not confirmed yet. " +
                                        "Check again or contact support; do not submit another deletion.",
                                ),
                        )
                }
                return false
            }
            val saved = repository.recovery()
            if (owner != generation) return false
            if (operation.deleted) {
                finishConfirmedCleanup(requireNotNull(saved))
                return false
            }
            mutableState.value = mutableState.value.copy(recovery = saved, operation = operation, error = null)
            return true
        }

        private fun finishConfirmedCleanup(saved: AccountDeletionRecovery) {
            if (cleanupJob?.isActive == true) return
            cleanupJob =
                viewModelScope.launch {
                    val outcome = repository.clearCompleted(saved)
                    val currentAccount = (sessions.state.value as? SessionState.Authenticated)?.user?.id
                    if (currentAccount != null && currentAccount != saved.accountId) return@launch
                    mutableState.value =
                        when (outcome) {
                            is Outcome.Success ->
                                mutableState.value.copy(
                                    recovery = null,
                                    operation = null,
                                    completed = saved.completion,
                                    error = null,
                                )
                            is Outcome.Failure -> mutableState.value.copy(recovery = saved, error = outcome.error)
                        }
                }
        }

        fun authorizeApple(returnUrl: String) {
            if (!mutableState.value.signedIn || mutableState.value.busy) return
            val owner = generation
            viewModelScope.launch {
                when (val result = accounts.appleDeletionReauthorizationUrl(returnUrl)) {
                    is Outcome.Success ->
                        if (owner ==
                            generation
                        ) {
                            mutableState.value = mutableState.value.copy(authorizationUrl = result.value)
                        }
                    is Outcome.Failure -> if (owner == generation) mutableState.value = mutableState.value.copy(error = result.error)
                }
            }
        }

        fun resume(appleGrant: String) {
            if (job?.isActive == true || !mutableState.value.signedIn) return
            val owner = generation
            job =
                viewModelScope.launch {
                    mutableState.value = mutableState.value.copy(busy = true, error = null)
                    try {
                        if (publish(repository.resume(appleGrant), owner)) poll(owner)
                    } finally {
                        if (owner == generation) mutableState.value = mutableState.value.copy(busy = false)
                    }
                }
        }

        fun consumeAuthorizationUrl() {
            mutableState.value = mutableState.value.copy(authorizationUrl = null)
        }

        fun consumeCompleted() {
            mutableState.value = mutableState.value.copy(completed = null)
        }

        private companion object {
            const val MAX_POLLS = 12
            const val MAX_POLL_DURATION_MILLIS = 60_000L
            const val MIN_POLL_MILLIS = 1000L
        }
    }
