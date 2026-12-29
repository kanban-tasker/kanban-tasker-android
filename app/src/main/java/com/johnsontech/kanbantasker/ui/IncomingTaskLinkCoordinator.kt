package com.johnsontech.kanbantasker.ui

import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class IncomingTaskLinkCoordinator {
    data class Request(
        val target: Pair<Int, Int>,
        val generation: Long,
    )

    private val generation = GenerationGuard()
    private var pending: Pair<Int, Int>? = null
    private var pendingOwner: TaskLinkRecovery.Owner? = null
    private var reminderAccount: Int? = null
    private val mutableTarget = MutableStateFlow<AppTaskDeepLink?>(null)
    private val mutableFailure = MutableStateFlow<AppTaskDeepLinkFailure?>(null)
    val target = mutableTarget.asStateFlow()
    val failure = mutableFailure.asStateFlow()

    fun request(
        workspaceId: Int,
        taskId: Int,
        owner: TaskLinkRecovery.Owner? = null,
        reminderAccount: Int? = null,
    ) {
        invalidatePresentation()
        pending = workspaceId to taskId
        pendingOwner = owner
        this.reminderAccount = reminderAccount
    }

    fun invalidatePresentation() {
        generation.advance()
        mutableTarget.value = null
        mutableFailure.value = null
    }

    fun discard() {
        pending = null
        pendingOwner = null
        reminderAccount = null
        invalidatePresentation()
    }

    fun discardReminder() {
        if (reminderAccount != null) discard()
    }

    fun takeForRecovery(owner: TaskLinkRecovery.Owner): TaskLinkRecovery.Target? {
        val target = pending ?: return null
        val sameSession = pendingOwner == owner
        discard()
        return if (sameSession) TaskLinkRecovery.Target(target.first, target.second, owner) else null
    }

    // Only a new link or invalidation advances ownership; repeated triggers share the same attempt.
    fun begin(owner: TaskLinkRecovery.Owner? = null): Request? {
        if (reminderAccount != null && reminderAccount != owner?.accountId) discard()
        if (pendingOwner != null && pendingOwner != owner) discard()
        if (pending != null && reminderAccount != null) pendingOwner = owner
        return pending?.let { Request(it, generation.current()) }
    }

    fun owns(request: Request): Boolean = generation.owns(request.generation) && pending == request.target

    fun publish(
        request: Request,
        result: Outcome<AppTaskDeepLink>,
        sessionIsCurrent: Boolean,
    ) {
        if (!sessionIsCurrent || !owns(request)) return
        pending = null
        pendingOwner = null
        reminderAccount = null
        when (result) {
            is Outcome.Success -> mutableTarget.value = result.value.copy(requestId = request.generation)
            is Outcome.Failure -> mutableFailure.value = AppTaskDeepLinkFailure(request.generation, taskLinkFailureMessage(result.error))
        }
    }

    fun consumeTarget(target: AppTaskDeepLink) {
        if (mutableTarget.value == target) mutableTarget.value = null
    }

    fun consumeFailure(failure: AppTaskDeepLinkFailure) {
        if (mutableFailure.value == failure) mutableFailure.value = null
    }
}
