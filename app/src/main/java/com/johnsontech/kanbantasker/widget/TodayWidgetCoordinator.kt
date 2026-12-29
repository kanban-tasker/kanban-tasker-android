package com.johnsontech.kanbantasker.widget

import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TodayWidgetCoordinator
    @Inject
    constructor(
        private val session: SessionRepository,
        private val access: AccessRepository,
        private val workspaces: WorkspaceRepository,
        private val taskMutations: TaskMutationSignals,
        private val delivery: TodayWidgetDelivery,
        private val refreshGate: TodayWidgetRefreshGate,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var observation: Job? = null
        private var mutationObservation: Job? = null

        fun start() {
            if (observation?.isActive == true) return
            observation =
                scope.launch {
                    refreshGate.reconcilePlacement(refreshNow = false)
                    combine(session.state, access.state, workspaces.selectedWorkspaceId) { current, permission, workspaceId ->
                        // A new balance or catalog does not change the widget's authority or its task list.
                        WidgetAuthorityState(current, coordinatorDecision(current, permission), workspaceId)
                    }.distinctUntilChanged()
                        .collect(::handleAuthorityState)
                }
            mutationObservation =
                scope.launch {
                    taskMutations.events.collect { mutation ->
                        if (shouldRefreshFor(mutation.workspaceId)) refreshGate.requestRefresh()
                    }
                }
        }

        private suspend fun handleAuthorityState(authority: WidgetAuthorityState) {
            when (authority.decision) {
                WidgetCoordinatorDecision.SIGNED_OUT -> publishSignedOut()
                WidgetCoordinatorDecision.LOCK -> publishUnavailable()
                WidgetCoordinatorDecision.LOCK_AND_REFRESH -> {
                    publishUnavailable()
                    refreshGate.requestRefresh()
                }
                WidgetCoordinatorDecision.REFRESH -> refreshGate.requestRefresh()
            }
        }

        private suspend fun publishSignedOut() = delivery.publishSignedOut()

        private suspend fun publishUnavailable() = delivery.publishUnavailable()

        private fun shouldRefreshFor(workspaceId: Int): Boolean =
            session.state.value is SessionState.Authenticated &&
                access.state.value is AccessState.Granted &&
                workspaces.selectedWorkspaceId.value == workspaceId
    }

@Singleton
class TodayWidgetDelivery
    @Inject
    constructor(
        private val stateWriter: WidgetStateWriter,
        private val updater: TodayWidgetUpdater,
        private val scheduler: TodayWidgetScheduler,
        private val placement: TodayWidgetPlacement,
    ) {
        suspend fun publishSignedOut() {
            stateWriter.signedOut()
            scheduler.cancelExpiration()
            if (placement.isPlaced()) updater.update()
        }

        suspend fun publishUnavailable() {
            stateWriter.unavailable()
            scheduler.cancelExpiration()
            if (placement.isPlaced()) updater.update()
        }
    }

internal data class WidgetAuthorityState(
    val session: SessionState,
    val decision: WidgetCoordinatorDecision,
    val workspaceId: Int?,
)

internal enum class WidgetCoordinatorDecision {
    SIGNED_OUT,
    LOCK,
    LOCK_AND_REFRESH,
    REFRESH,
}

internal fun coordinatorDecision(
    session: SessionState,
    access: AccessState,
): WidgetCoordinatorDecision =
    when (session) {
        SessionState.SignedOut -> WidgetCoordinatorDecision.SIGNED_OUT
        is SessionState.Locked -> WidgetCoordinatorDecision.LOCK_AND_REFRESH
        SessionState.Restoring -> WidgetCoordinatorDecision.LOCK_AND_REFRESH
        is SessionState.Authenticated ->
            when (access) {
                is AccessState.Denied, is AccessState.Unavailable -> WidgetCoordinatorDecision.LOCK
                AccessState.Loading -> WidgetCoordinatorDecision.LOCK
                is AccessState.Granted -> WidgetCoordinatorDecision.REFRESH
            }
    }
