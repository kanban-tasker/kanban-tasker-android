package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoverySignals
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccountDeletionOperation
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import com.johnsontech.kanbantasker.core.model.AccountDeletionStart
import com.johnsontech.kanbantasker.core.model.AccountDeletionState
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AccountDeletionRequest
import com.johnsontech.kanbantasker.core.network.AccountDeletionResumeRequest
import com.johnsontech.kanbantasker.core.network.AccountDeletionStatusRequest
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkJson
import com.johnsontech.kanbantasker.core.network.ProblemDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException
import retrofit2.Response
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultAccountDeletionRepository
    @Inject
    constructor(
        private val api: KanbanApiService,
        private val support: RepositorySupport,
        private val sessions: SessionRepository,
        private val receipts: DeletionRecoveryPersistence,
        private val signals: AccountDeletionRecoverySignals,
        private val cleanup: ConfirmedDeletionCleanup,
    ) : AccountDeletionRepository {
        private val admission = Mutex()
        override val recoveryUpdates = signals.events

        override suspend fun recovery(): AccountDeletionRecovery? = receipts.read(accountId())

        override suspend fun current(): Outcome<AccountDeletionOperation?> =
            support.call(requireAccess = false) { authority ->
                val authorization = initiatingAuthorization()
                if (!supportsDurableDeletion()) return@call null
                val response = api.currentDeletion()
                if (response.code() == NOT_FOUND && response.problemCode() == "account_deletion_operation_not_found") return@call null
                if (!response.isSuccessful) throw HttpException(response)
                val operation = requireNotNull(response.body()).toOperation()
                authority.ensureCurrent()
                acceptAndAcknowledge(operation, authority, authorization)
            }

        override suspend fun begin(
            confirmation: String,
            appleGrant: String?,
        ): Outcome<AccountDeletionStart> =
            admission.withLock {
                val result =
                    support.call(requireAccess = false) { authority ->
                        val authorization = initiatingAuthorization()
                        check(receipts.read(authority.accountId) == null) { "Check the existing deletion request before continuing." }
                        if (!supportsDurableDeletion()) {
                            authority.ensureCurrent()
                            val result = api.deleteAccount(AccountDeletionRequest(confirmation, appleGrant), authorization)
                            require(result.deleted) { "Deletion was not confirmed." }
                            return@call AccountDeletionStart.LegacyCompleted(result)
                        }
                        authority.ensureCurrent()
                        receipts.start(authority.accountId)
                        authority.ensureCurrent()
                        val operation = api.beginDeletion(AccountDeletionRequest(confirmation, appleGrant), authorization).toOperation()
                        authority.ensureCurrent()
                        AccountDeletionStart.Accepted(acceptAndAcknowledge(operation, authority, authorization))
                    }
                signals.requestCheck()
                result
            }

        override suspend fun resume(appleGrant: String): Outcome<AccountDeletionOperation> =
            support.call(requireAccess = false) { authority ->
                val authorization = initiatingAuthorization()
                val operation = api.resumeDeletion(AccountDeletionResumeRequest(appleGrant), authorization).toOperation()
                authority.ensureCurrent()
                acceptAndAcknowledge(operation, authority, authorization)
            }

        override suspend fun status(recovery: AccountDeletionRecovery): Outcome<AccountDeletionOperation> {
            if (!mayRead(recovery)) return Outcome.Failure(AppError.Authentication("Sign in to the same account to recover deletion."))
            if (System.currentTimeMillis() - recovery.createdAtMillis >= DELETION_RECOVERY_LIFETIME_MILLIS) {
                return Outcome.Failure(AppError.Conflict("Deletion recovery expired. Contact support; do not submit another deletion."))
            }
            val remaining = recovery.retryAtMillis - System.currentTimeMillis()
            if (remaining > 0) return Outcome.Failure(AppError.RateLimited(remaining))
            return readStatus(recovery)
        }

        private suspend fun readStatus(recovery: AccountDeletionRecovery): Outcome<AccountDeletionOperation> =
            runCatching {
                val receipt = requireNotNull(recovery.statusReceipt) { "Sign in to recover the interrupted request." }
                val operation = api.deletionStatus(AccountDeletionStatusRequest(receipt)).toOperation()
                require(operation.operationId == recovery.operationId)
                check(mayRead(recovery)) { "Account changed." }
                receipts.save(recovery.accountId, operation)
                operation
            }.fold(
                onSuccess = { Outcome.Success(it) },
                onFailure = { exception ->
                    if (exception is CancellationException) throw exception
                    val error = support.operationFailure(exception).error
                    if (error is AppError.RateLimited) receipts.defer(recovery, error.retryAfterMillis)
                    Outcome.Failure(error)
                },
            )

        private suspend fun acceptAndAcknowledge(
            operation: AccountDeletionOperation,
            authority: RepositoryOperation,
            authorization: String,
        ): AccountDeletionOperation {
            val saved = receipts.save(authority.accountId, operation)
            if (operation.state != AccountDeletionState.PENDING) return operation
            authority.ensureCurrent()
            val request = AccountDeletionStatusRequest(requireNotNull(saved.statusReceipt))
            val acknowledged =
                try {
                    api.acknowledgeDeletion(request, authorization).toOperation()
                } catch (exception: HttpException) {
                    if (exception.code() != UNAUTHORIZED) throw exception
                    api.deletionStatus(request).toOperation()
                }
            authority.ensureCurrent()
            require(acknowledged.operationId == operation.operationId)
            receipts.save(authority.accountId, acknowledged)
            return acknowledged
        }

        override suspend fun clearCompleted(recovery: AccountDeletionRecovery): Outcome<Unit> = cleanup.complete(recovery)

        private fun accountId(): Int? = (sessions.state.value as? SessionState.Authenticated)?.user?.id

        private fun initiatingAuthorization(): String = "Bearer ${requireNotNull(sessions.currentAccessToken())}"

        private fun mayRead(recovery: AccountDeletionRecovery): Boolean =
            recovery.backend == receipts.backend && (accountId() == null || accountId() == recovery.accountId)

        private suspend fun supportsDurableDeletion(): Boolean {
            val response = api.deletionCapabilities()
            if (response.code() == NOT_FOUND && response.problemCode() == null) return false
            if (!response.isSuccessful) throw HttpException(response)
            val capabilities = requireNotNull(response.body())
            require(capabilities.version == 1 && capabilities.durableDeletion)
            return true
        }
    }

private fun Response<*>.problemCode(): String? =
    errorBody()?.source()?.peek()?.readUtf8()?.let { body ->
        runCatching { NetworkJson.decodeFromString<ProblemDetails>(body).resolvedCode() }.getOrNull()
    }

private const val NOT_FOUND = 404
private const val UNAUTHORIZED = 401
