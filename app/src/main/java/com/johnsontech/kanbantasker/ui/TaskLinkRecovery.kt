package com.johnsontech.kanbantasker.ui

import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.SessionState
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Only the one-use lookup ID crosses the activity restart. No intent supplies a task or authority. */
@Singleton
class TaskLinkRecovery
    @Inject
    constructor() {
        internal data class Owner(
            val accountId: Int,
            val generation: Long,
        )

        internal data class Target(
            val workspaceId: Int,
            val taskId: Int,
            val owner: Owner,
        )

        private var pending: Pair<String, Target>? = null

        @Synchronized
        internal fun offer(target: Target): String {
            val id = UUID.randomUUID().toString()
            pending = id to target
            return id
        }

        @Synchronized
        internal fun take(id: String): Target? {
            val current = pending?.takeIf { it.first == id } ?: return null
            pending = null
            return current.second
        }

        @Synchronized
        internal fun clear() {
            pending = null
        }
    }

internal fun SessionRepository.activeSessionOwner(): TaskLinkRecovery.Owner? {
    val session = state.value as? SessionState.Authenticated ?: return null
    if (generation != session.generation || retiringGeneration == session.generation) return null
    return TaskLinkRecovery.Owner(session.user.id, session.generation)
}

internal fun SessionRepository.readyTaskLinkOwner(state: AppUiState): TaskLinkRecovery.Owner? {
    val ready = state as? AppUiState.Ready ?: return null
    if (ready.recreateFeatures) return null
    return activeSessionOwner()?.takeIf { it.accountId == ready.user.id }
}

internal fun SessionState.acceptsReminder(accountId: Int?): Boolean =
    when (this) {
        SessionState.Restoring -> true
        SessionState.SignedOut -> accountId == null
        is SessionState.Authenticated -> accountId == null || accountId == user.id
        is SessionState.Locked -> !signOutPending && (accountId == null || accountId == user?.id)
    }
