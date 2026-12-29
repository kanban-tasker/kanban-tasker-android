package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.CacheScope
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AuthenticatedRequestOwner
import com.johnsontech.kanbantasker.core.network.AuthenticatedRequestOwnership
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

class RepositorySupport
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
        private val accessRepository: AccessRepository,
        private val environment: EnvironmentConfig,
        private val errorMapper: NetworkErrorMapper,
    ) {
        fun currentUser(): AuthUser? = (sessionRepository.state.value as? SessionState.Authenticated)?.user

        fun scope(workspaceId: Int? = null): CacheScope? =
            currentUser()?.let { user ->
                scopeFor(user.id, workspaceId)
            }

        fun scopeFor(
            accountId: Int,
            workspaceId: Int? = null,
        ): CacheScope = CacheScope(environment.name, accountId.toString(), workspaceId)

        suspend fun <T> call(
            requireAccess: Boolean = true,
            expectedOwner: CollectionOwner? = null,
            block: suspend (RepositoryOperation) -> T,
        ): Outcome<T> {
            val user = currentUser()
            if (user == null) {
                return Outcome.Failure(AppError.Authentication("Sign in to continue.", terminal = true))
            }
            if (requireAccess && accessRepository.state.value !is AccessState.Granted) {
                return Outcome.Failure(AppError.Access("Cloud access must be validated before loading workspace data."))
            }
            val operation = operationFor(user.id, requireAccess)
            val result =
                runCatching {
                    operation.ensureOwner(expectedOwner)
                    operation.ensureCurrent()
                    val value = AuthenticatedRequestOwnership.withOwner(operation.requestOwner()) { block(operation) }
                    operation.ensureCurrent()
                    value
                }
            return result.fold(
                onSuccess = { Outcome.Success(it) },
                onFailure = { error -> operationFailure(error) },
            )
        }

        internal suspend fun <T> withOwnedRequest(
            accountId: Int,
            block: suspend () -> T,
        ): T {
            val operation = operationFor(accountId, requireAccess = true)
            operation.ensureCurrent()
            return AuthenticatedRequestOwnership.withOwner(operation.requestOwner()) { block() }
        }

        private fun operationFor(
            accountId: Int,
            requireAccess: Boolean,
        ) = RepositoryOperation(
            RepositoryAuthority(environment.name, accountId, sessionRepository.generation, accessRepository.generation, requireAccess),
            sessionRepository,
            accessRepository,
        )

        internal fun operationFailure(error: Throwable): Outcome.Failure {
            if (error is CancellationException) throw error
            return when (error) {
                is StaleSessionOperationException ->
                    Outcome.Failure(AppError.Authentication("The signed-in account changed while the request was running."))
                is StaleAccessOperationException ->
                    Outcome.Failure(AppError.Access("Cloud access changed while the request was running. Please try again."))
                else -> Outcome.Failure(errorMapper.map(error))
            }
        }
    }

internal suspend fun <T> RepositorySupport.callMutationThenBestEffortRefresh(
    expectedOwner: CollectionOwner? = null,
    mutation: suspend (RepositoryOperation) -> T,
    refresh: suspend (RepositoryOperation, T) -> Unit,
): Outcome<T> {
    var initiatingOperation: RepositoryOperation? = null
    val mutationOutcome =
        call(expectedOwner = expectedOwner) { operation ->
            initiatingOperation = operation
            mutation(operation)
        }
    if (mutationOutcome is Outcome.Success) {
        // The server response confirms the mutation. A cache reload is a separate read and
        // must not turn that confirmed success into a retryable create/update failure.
        val operation = checkNotNull(initiatingOperation)
        runCatching {
            operation.ensureCurrent()
            AuthenticatedRequestOwnership.withOwner(operation.requestOwner()) {
                refresh(operation, mutationOutcome.value)
            }
        }.onFailure { error -> if (error is CancellationException) throw error }
    }
    return mutationOutcome
}

class RepositoryOperation internal constructor(
    private val authority: RepositoryAuthority,
    private val sessionRepository: SessionRepository,
    private val accessRepository: AccessRepository,
) {
    val accountId: Int get() = authority.accountId

    internal fun requestOwner() = AuthenticatedRequestOwner(authority.accountId, authority.sessionGeneration, ::ensureCurrent)

    internal fun ensureOwner(expected: CollectionOwner?) {
        if (expected == null) return
        val actual = CollectionOwner(authority.environment, authority.accountId, authority.sessionGeneration, authority.accessGeneration)
        if (expected != actual) throw StaleSessionOperationException()
    }

    fun scope(workspaceId: Int? = null): CacheScope = CacheScope(authority.environment, authority.accountId.toString(), workspaceId)

    fun ensureCurrent() {
        if (!sessionIsCurrent()) throw StaleSessionOperationException()
        if (!accessIsCurrent()) throw StaleAccessOperationException()
    }

    private fun sessionIsCurrent(): Boolean {
        val currentAccountId = (sessionRepository.state.value as? SessionState.Authenticated)?.user?.id
        return currentAccountId == authority.accountId && sessionRepository.generation == authority.sessionGeneration
    }

    private fun accessIsCurrent(): Boolean =
        !authority.requireAccess ||
            (
                accessRepository.state.value is AccessState.Granted &&
                    accessRepository.generation == authority.accessGeneration
            )
}

internal data class RepositoryAuthority(
    val environment: String,
    val accountId: Int,
    val sessionGeneration: Long,
    val accessGeneration: Long,
    val requireAccess: Boolean,
)

private class StaleSessionOperationException : RuntimeException()

private class StaleAccessOperationException : RuntimeException()
