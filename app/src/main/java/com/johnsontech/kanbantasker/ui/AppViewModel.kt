package com.johnsontech.kanbantasker.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.session.SignOutCoordinator
import com.johnsontech.kanbantasker.session.WorkspaceBootstrapper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface AppUiState {
    data object Restoring : AppUiState

    data object SigningOut : AppUiState

    data object SignedOut : AppUiState

    data class Validating(
        val user: AuthUser,
    ) : AppUiState

    data class Ready(
        val user: AuthUser,
        val recreateFeatures: Boolean = false,
    ) : AppUiState

    data class Locked(
        val user: AuthUser?,
        val reason: String,
        val retryable: Boolean,
    ) : AppUiState
}

data class AppTaskDeepLink(
    val workspaceId: Int,
    val boardId: Int,
    val taskId: Int,
    val requestId: Long = 0,
) : AppTaskDeepLinkNotice

@HiltViewModel
class AppViewModel
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
        private val accessRepository: AccessRepository,
        private val workspaceRepository: WorkspaceRepository,
        private val workspaceBootstrapper: WorkspaceBootstrapper,
        private val boardRepository: BoardRepository,
        private val signOutCoordinator: SignOutCoordinator,
    ) : ViewModel() {
        internal val currentAccess = accessRepository.state
        private val mutableState = MutableStateFlow<AppUiState>(AppUiState.Restoring)
        private val generation = GenerationGuard()
        private val featureViewModelAccountGuard = FeatureViewModelAccountGuard()
        private val incomingTaskLinks = IncomingTaskLinkCoordinator()
        private var recreateFeaturesAfterAccessRecovery = false

        // Activity delegates are replaced on rotation, but an in-flight Connect may still finish.
        internal var observeTodoConnect = false
        val state: StateFlow<AppUiState> = mutableState.asStateFlow()
        val taskDeepLink: StateFlow<AppTaskDeepLink?> = incomingTaskLinks.target
        val taskDeepLinkFailure: StateFlow<AppTaskDeepLinkFailure?> = incomingTaskLinks.failure

        init {
            viewModelScope.launch {
                sessionRepository.state.collect { session ->
                    if (mutableState.value !is AppUiState.SigningOut || session is SessionState.SignedOut) presentSession(session)
                }
            }
            viewModelScope.launch { sessionRepository.restore() }
            viewModelScope.launch {
                accessRepository.state.collect { access ->
                    if (mutableState.value is AppUiState.Ready) lockReadyStateIfAccessWasLost(access)
                }
            }
        }

        private suspend fun presentSession(session: SessionState) {
            val token = generation.advance()
            incomingTaskLinks.invalidatePresentation()
            when (session) {
                SessionState.Restoring -> mutableState.value = AppUiState.Restoring
                SessionState.SignedOut -> {
                    incomingTaskLinks.discardReminder()
                    accessRepository.clear()
                    mutableState.value = AppUiState.SignedOut
                }
                is SessionState.Locked -> {
                    accessRepository.clear()
                    mutableState.value = AppUiState.Locked(session.user, session.reason, retryable = !session.signOutPending)
                }
                is SessionState.Authenticated -> validateAccess(session.user, token)
            }
        }

        fun retry() {
            if (mutableState.value is AppUiState.SigningOut) return
            when (val session = sessionRepository.state.value) {
                is SessionState.Authenticated -> {
                    val token = generation.advance()
                    viewModelScope.launch { validateAccess(session.user, token) }
                }
                is SessionState.Locked -> if (session.signOutPending) logout() else retryLockedSession(session)
                SessionState.Restoring -> viewModelScope.launch { sessionRepository.restore() }
                SessionState.SignedOut -> mutableState.value = AppUiState.SignedOut
            }
        }

        private fun retryLockedSession(session: SessionState.Locked) {
            val token = generation.advance()
            viewModelScope.launch {
                val result = sessionRepository.refresh()
                if (result is Outcome.Failure && generation.owns(token)) {
                    mutableState.value = AppUiState.Locked(session.user, result.error.message, retryable = true)
                }
            }
        }

        fun logout() {
            if (mutableState.value is AppUiState.SigningOut) return
            val owner = sessionRepository.generation
            val token = generation.advance()
            incomingTaskLinks.discard()
            mutableState.value = AppUiState.SigningOut
            viewModelScope.launch {
                signOutCoordinator.signOut(owner)
                // Repeated storage failures may produce an equal Locked value and no new Flow emission.
                if (generation.owns(token) && mutableState.value is AppUiState.SigningOut) presentSession(sessionRepository.state.value)
            }
        }

        internal fun requestTaskDeepLink(
            workspaceId: Int,
            taskId: Int,
            expectedOwner: TaskLinkRecovery.Owner? = null,
            reminderAccount: Int? = null,
        ): Boolean {
            val session = sessionRepository.state.value
            if (mutableState.value is AppUiState.SigningOut || !session.acceptsReminder(reminderAccount)) return false
            val owner = sessionRepository.activeSessionOwner()
            if (session is SessionState.Authenticated && owner == null) return false
            if (expectedOwner != null && owner != expectedOwner) return false
            incomingTaskLinks.request(workspaceId, taskId, owner, reminderAccount)
            if (mutableState.value is AppUiState.Ready) resolvePendingDeepLink()
            return true
        }

        internal fun takeTaskForRecovery(): TaskLinkRecovery.Target? {
            val ready = mutableState.value as? AppUiState.Ready ?: return null
            val owner = sessionRepository.activeSessionOwner() ?: return null
            if (!ready.recreateFeatures || owner.accountId != ready.user.id || accessRepository.state.value !is AccessState.Granted) {
                return null
            }
            return incomingTaskLinks.takeForRecovery(owner)
        }

        fun consumeTaskDeepLinkNotice(notice: AppTaskDeepLinkNotice) {
            when (notice) {
                is AppTaskDeepLink -> incomingTaskLinks.consumeTarget(notice)
                is AppTaskDeepLinkFailure -> incomingTaskLinks.consumeFailure(notice)
            }
        }

        fun requiresFeatureViewModelRecreation(accountId: Int): Boolean =
            featureViewModelAccountGuard.claim(accountId) == FeatureViewModelAccountDecision.RECREATE

        private suspend fun validateAccess(
            user: AuthUser,
            token: Long,
        ) {
            // Another activity can start while sign-out is waiting for provider cleanup.
            if (sessionRepository.activeSessionOwner()?.accountId != user.id) {
                mutableState.value = AppUiState.Restoring
                return
            }
            mutableState.value = AppUiState.Validating(user)
            when (val access = accessRepository.refreshWorkspaceAccess()) {
                is Outcome.Failure -> publishLockedIfCurrent(user, token, access.error.message)
                is Outcome.Success -> refreshWorkspacesIfAuthorized(user, token)
            }
        }

        private suspend fun refreshWorkspacesIfAuthorized(
            user: AuthUser,
            token: Long,
        ) {
            fun stillAuthorized(): Boolean {
                if (!generation.owns(token) || sessionRepository.activeSessionOwner()?.accountId != user.id) return false
                val lost = startupAccessLoss(accessRepository.state.value)
                if (lost != null) publishLockedIfCurrent(user, token, lost)
                return lost == null
            }

            if (!stillAuthorized()) return
            val result = workspaceBootstrapper.prepare()
            if (!stillAuthorized()) return
            if (result is Outcome.Failure) return publishLockedIfCurrent(user, token, result.error.message)
            mutableState.value = AppUiState.Ready(user, recreateFeaturesAfterAccessRecovery)
            recreateFeaturesAfterAccessRecovery = false
            resolvePendingDeepLink()
        }

        private fun lockReadyStateIfAccessWasLost(access: AccessState) {
            val current = mutableState.value as? AppUiState.Ready ?: return
            val reason = accessLossReason(access) ?: return
            recreateFeaturesAfterAccessRecovery = true
            generation.advance()
            incomingTaskLinks.invalidatePresentation()
            mutableState.value = AppUiState.Locked(current.user, reason, retryable = true)
        }

        private fun publishLockedIfCurrent(
            user: AuthUser,
            token: Long,
            reason: String,
        ) {
            if (generation.owns(token)) {
                mutableState.value = AppUiState.Locked(user, reason, retryable = true)
            }
        }

        private fun resolvePendingDeepLink() {
            // The old activity never selects a workspace or queries the task on behalf of its replacement.
            val owner = sessionRepository.readyTaskLinkOwner(mutableState.value) ?: return
            val request = incomingTaskLinks.begin(owner) ?: return
            val sessionToken = generation.current()
            val isCurrent = {
                generation.owns(sessionToken) &&
                    incomingTaskLinks.owns(request) &&
                    sessionRepository.activeSessionOwner() == owner &&
                    accessRepository.state.value is AccessState.Granted
            }
            viewModelScope.launch {
                val result =
                    resolveTaskDeepLink(
                        request = request.target,
                        selectWorkspace = workspaceRepository::select,
                        refreshWorkspaces = workspaceRepository::refresh,
                        findTask = boardRepository::task,
                        ensureCurrent = { if (!isCurrent()) throw CancellationException("Task link no longer active.") },
                    )
                incomingTaskLinks.publish(request, result, sessionIsCurrent = isCurrent())
            }
        }
    }

internal suspend fun resolveTaskDeepLink(
    request: Pair<Int, Int>,
    selectWorkspace: suspend (Int) -> Outcome<Unit>,
    refreshWorkspaces: suspend () -> Outcome<List<com.johnsontech.kanbantasker.core.model.Workspace>>,
    findTask: suspend (Int, Int) -> Outcome<com.johnsontech.kanbantasker.core.model.KanbanTask>,
    ensureCurrent: () -> Unit = {},
): Outcome<AppTaskDeepLink> {
    val workspaceId = request.first
    val taskId = request.second
    ensureCurrent()
    if (selectWorkspace(workspaceId) is Outcome.Failure) {
        ensureCurrent()
        val refreshed = refreshWorkspaces()
        if (refreshed is Outcome.Failure) return refreshed
        ensureCurrent()
        val selected = selectWorkspace(workspaceId)
        if (selected is Outcome.Failure) return selected
    }
    ensureCurrent()
    return when (val task = findTask(workspaceId, taskId)) {
        is Outcome.Success -> Outcome.Success(AppTaskDeepLink(workspaceId, task.value.boardId, task.value.id))
        is Outcome.Failure -> task
    }
}

internal fun accessLossReason(access: AccessState): String? =
    when (access) {
        is AccessState.Denied -> access.reason
        is AccessState.Unavailable -> access.reason
        AccessState.Loading, is AccessState.Granted -> null
    }

internal enum class FeatureViewModelAccountDecision {
    KEEP,
    RECREATE,
}

internal class FeatureViewModelAccountGuard {
    private var renderedAccountId: Int? = null

    fun claim(accountId: Int): FeatureViewModelAccountDecision {
        val currentAccountId = renderedAccountId
        if (currentAccountId == null) {
            renderedAccountId = accountId
            return FeatureViewModelAccountDecision.KEEP
        }
        return if (currentAccountId == accountId) {
            FeatureViewModelAccountDecision.KEEP
        } else {
            FeatureViewModelAccountDecision.RECREATE
        }
    }
}

// A concurrent authority check can revoke a startup grant before the first Ready state.
// A current validation must finish in either Ready or a retryable lock.
internal fun startupAccessLoss(access: AccessState): String? =
    when (access) {
        AccessState.Loading -> "Your access changed. Please try again."
        else -> accessLossReason(access)
    }
