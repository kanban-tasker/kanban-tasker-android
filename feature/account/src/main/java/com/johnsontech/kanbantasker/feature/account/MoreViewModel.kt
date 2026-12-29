package com.johnsontech.kanbantasker.feature.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.Workspace
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MoreUiState(
    val user: AuthUser? = null,
    val selectedWorkspace: Workspace? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: AppError? = null,
)

@HiltViewModel
class MoreViewModel
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
        private val accountRepository: AccountRepository,
        private val workspaceRepository: WorkspaceRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(MoreUiState())
        val state: StateFlow<MoreUiState> = mutableState.asStateFlow()
        private var loadedAccountId: Int? = null

        init {
            observeWorkspaceContext()
            observeSession()
        }

        fun refresh() {
            val accountContext = authenticatedContext() ?: return
            if (mutableState.value.refreshing) return
            mutableState.value = mutableState.value.copy(refreshing = true, error = null)
            viewModelScope.launch {
                val user = accountRepository.currentUser()
                if (!accountContext.isCurrent()) return@launch
                val failure = user.errorOrNull()
                mutableState.value =
                    mutableState.value.copy(
                        user = user.valueOrNull() ?: mutableState.value.user,
                        loading = false,
                        refreshing = false,
                        error = failure,
                    )
            }
        }

        fun dismissError() {
            mutableState.value = mutableState.value.copy(error = null)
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
            val accountChanged = loadedAccountId != user.id
            mutableState.value =
                mutableState.value.copy(
                    user = if (accountChanged) user else mutableState.value.user ?: user,
                    loading = accountChanged,
                    error = null,
                )
            if (accountChanged) {
                loadedAccountId = user.id
                refresh()
            }
        }

        private fun clearAccount() {
            loadedAccountId = null
            mutableState.value = MoreUiState(loading = false)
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
    }

private fun <T> Outcome<T>.valueOrNull(): T? = (this as? Outcome.Success<T>)?.value

private fun Outcome<*>.errorOrNull(): AppError? = (this as? Outcome.Failure)?.error
