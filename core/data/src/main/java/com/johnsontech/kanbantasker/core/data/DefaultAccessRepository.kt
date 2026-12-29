package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.common.map
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AuthenticatedRequestOwner
import com.johnsontech.kanbantasker.core.network.AuthenticatedRequestOwnership
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultAccessRepository
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
        private val overviewFetcher: AccessOverviewFetcher,
        @param:ApplicationScope private val applicationScope: CoroutineScope,
    ) : AccessRepository {
        private val mutableState = MutableStateFlow<AccessState>(AccessState.Loading)
        private val authorityGeneration = GenerationGuard()
        private val refreshGeneration = GenerationGuard()
        private val refreshFlightMutex = Mutex()
        private var refreshFlight: AccessRefreshFlight? = null

        @Volatile
        private var grantedAuthority: AccessRefreshAuthority? = null
        override val state: StateFlow<AccessState> = mutableState.asStateFlow()
        override val generation: Long get() = authorityGeneration.current()

        override suspend fun refreshWorkspaceAccess(): Outcome<Unit> {
            val authority = sessionRepository.captureSessionAuthority() ?: return invalidateMissingAuthority()
            val flight = acquireRefreshFlight(authority, workspaceOnly = true) ?: return staleAccountFailure()
            return awaitRefresh(flight).map { Unit }
        }

        override suspend fun refresh(): Outcome<BillingOverview> {
            val authority = sessionRepository.captureSessionAuthority() ?: return invalidateMissingAuthority()
            return refreshForSession(authority.accountId, authority.sessionGeneration)
        }

        override suspend fun refreshForSession(
            accountId: Int,
            sessionGeneration: Long,
        ): Outcome<BillingOverview> {
            val authority = AccessRefreshAuthority(accountId, sessionGeneration)
            // A full read can serve admission, but admission alone can never satisfy a plan or credit read.
            // If startup is already in flight, honor its denial or rollback overview before asking for details.
            while (true) {
                val flight = acquireRefreshFlight(authority, workspaceOnly = false) ?: return staleAccountFailure()
                when (val result = awaitRefresh(flight)) {
                    is Outcome.Failure -> return result
                    is Outcome.Success -> result.value.overview?.let { return Outcome.Success(it) }
                }
                if (mutableState.value !is AccessState.Granted) return staleAccountFailure()
            }
        }

        private suspend fun awaitRefresh(flight: AccessRefreshFlight): Outcome<AccessState.Granted> =
            try {
                flight.result.await()
            } finally {
                refreshFlightMutex.withLock {
                    flight.callers = (flight.callers - 1).coerceAtLeast(0)
                    if (refreshFlight === flight && flight.callers == 0 && !flight.result.isActive) {
                        refreshFlight = null
                    }
                }
            }

        private suspend fun acquireRefreshFlight(
            authority: AccessRefreshAuthority,
            workspaceOnly: Boolean,
        ): AccessRefreshFlight? =
            refreshFlightMutex.withLock {
                if (!authority.isActive(sessionRepository)) return@withLock null
                // An already open Billing screen must keep receiving complete, fresh details.
                val fullGrant = (mutableState.value as? AccessState.Granted)?.overview != null && grantedAuthority == authority
                refreshFlight
                    ?.takeIf { it.canServe(authority, refreshGeneration.current(), workspaceOnly) }
                    ?.also { it.callers += 1 }
                    ?: createRefreshFlight(authority, workspaceOnly && !fullGrant)
            }

        private fun createRefreshFlight(
            authority: AccessRefreshAuthority,
            workspaceOnly: Boolean,
        ): AccessRefreshFlight {
            val requestGeneration = refreshGeneration.advance()
            prepareForRefresh(authority)
            val result =
                applicationScope.async(start = CoroutineStart.LAZY) {
                    performRefresh(authority, requestGeneration, workspaceOnly)
                }
            val flight =
                AccessRefreshFlight(
                    authority = authority,
                    requestGeneration = requestGeneration,
                    workspaceOnly = workspaceOnly,
                    result = result,
                    callers = 1,
                )
            refreshFlight = flight
            result.start()
            return flight
        }

        private suspend fun performRefresh(
            authority: AccessRefreshAuthority,
            requestGeneration: Long,
            workspaceOnly: Boolean,
        ): Outcome<AccessState.Granted> {
            if (!ownsRequest(requestGeneration, authority)) return staleAccountFailure()
            val owner =
                AuthenticatedRequestOwner(authority.accountId, authority.sessionGeneration) {
                    check(ownsRequest(requestGeneration, authority)) { "Access request ownership changed." }
                }
            val result =
                AuthenticatedRequestOwnership.withOwner(owner) {
                    overviewFetcher.fetch(authority.accountId, workspaceOnly) { ownsRequest(requestGeneration, authority) }
                }
            if (!ownsRequest(requestGeneration, authority)) return staleAccountFailure()
            when (result) {
                is Outcome.Success -> {
                    grantedAuthority = authority
                    mutableState.value = result.value
                }
                is Outcome.Failure -> invalidateAuthority(result.error.toAccessFailureState())
            }
            return result
        }

        override fun lock(reason: String) {
            refreshGeneration.advance()
            authorityGeneration.advance()
            grantedAuthority = null
            mutableState.value = AccessState.Unavailable(reason)
        }

        override fun clear() {
            refreshGeneration.advance()
            authorityGeneration.advance()
            grantedAuthority = null
            mutableState.value = AccessState.Loading
        }

        private fun ownsRequest(
            requestGeneration: Long,
            authority: AccessRefreshAuthority,
        ): Boolean = refreshGeneration.owns(requestGeneration) && authority.isActive(sessionRepository)

        private fun invalidateMissingAuthority(): Outcome.Failure {
            if (sessionRepository.state.value is SessionState.Authenticated) {
                val failure = staleAccountFailure()
                invalidateAuthority(AccessState.Unavailable(failure.error.message))
                return failure
            }
            val error = AppError.Authentication("Sign in to continue.", terminal = true)
            invalidateAuthority(AccessState.Denied(error.message))
            return Outcome.Failure(error)
        }

        private fun invalidateAuthority(state: AccessState) {
            authorityGeneration.advance()
            grantedAuthority = null
            mutableState.value = state
        }

        private fun prepareForRefresh(authority: AccessRefreshAuthority) {
            val retainsGrant = mutableState.value is AccessState.Granted && grantedAuthority == authority
            if (retainsGrant) return
            if (mutableState.value is AccessState.Granted) authorityGeneration.advance()
            grantedAuthority = null
            mutableState.value = AccessState.Loading
        }
    }

internal fun staleAccountFailure(): Outcome.Failure =
    Outcome.Failure(AppError.Authentication("The signed-in account changed while access was being validated."))

private fun AppError.toAccessFailureState(): AccessState =
    when (this) {
        is AppError.Access -> AccessState.Denied(message)
        is AppError.FeatureDenied -> if (billingState == "unavailable") AccessState.Unavailable(message) else AccessState.Denied(message)
        else -> AccessState.Unavailable(message)
    }

private data class AccessRefreshAuthority(
    val accountId: Int,
    val sessionGeneration: Long,
)

// Sign-out retires a session before provider cleanup finishes. Reject new work
// without invalidating the outgoing grant needed to unregister its push token.
private fun AccessRefreshAuthority.isActive(repository: SessionRepository): Boolean =
    repository.captureSessionAuthority() == this && repository.retiringGeneration != sessionGeneration

private data class AccessRefreshFlight(
    val authority: AccessRefreshAuthority,
    val requestGeneration: Long,
    val workspaceOnly: Boolean,
    val result: Deferred<Outcome<AccessState.Granted>>,
    var callers: Int,
) {
    fun canServe(
        requestedAuthority: AccessRefreshAuthority,
        currentAccessGeneration: Long,
        needsWorkspaceOnly: Boolean,
    ): Boolean =
        authority == requestedAuthority &&
            requestGeneration == currentAccessGeneration &&
            (result.isActive || (callers > 0 && (!workspaceOnly || needsWorkspaceOnly)))
}

private fun SessionRepository.captureSessionAuthority(): AccessRefreshAuthority? {
    val generationBefore = generation
    val session = state.value as? SessionState.Authenticated ?: return null
    val generationAfter = generation
    return if (generationBefore == generationAfter && session.generation == generationAfter) {
        AccessRefreshAuthority(session.user.id, generationAfter)
    } else {
        null
    }
}
