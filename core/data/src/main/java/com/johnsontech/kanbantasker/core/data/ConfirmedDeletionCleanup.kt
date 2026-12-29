package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountDataCleaner
import com.johnsontech.kanbantasker.core.domain.DeletedAccountSessionCleaner
import com.johnsontech.kanbantasker.core.domain.ListConversionRecoveryStore
import com.johnsontech.kanbantasker.core.model.AccountDeletionOperation
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import com.johnsontech.kanbantasker.core.model.AccountDeletionState
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

class ConfirmedDeletionCleanup
    @Inject
    constructor(
        private val receipts: DeletionRecoveryPersistence,
        private val accounts: AccountDataCleaner,
        private val sessions: DeletedAccountSessionCleaner,
        private val conversions: ListConversionRecoveryStore,
        private val environment: EnvironmentConfig,
    ) {
        suspend fun complete(recovery: AccountDeletionRecovery): Outcome<Unit> =
            runCatching {
                val stored = requireNotNull(receipts.read(recovery.accountId))
                require(stored.backend == recovery.backend && stored.operationId == recovery.operationId)
                require(stored.completion?.deleted == true)
                accounts.clear(stored.accountId)
                conversions.purgeDeletedAccount(stored.backend, environment.name, stored.accountId)
                check(sessions.clearIfOwned(stored.accountId)) { "The signed-in account changed." }
                receipts.complete(
                    AccountDeletionOperation(
                        requireNotNull(stored.operationId),
                        AccountDeletionState.COMPLETED,
                        true,
                        null,
                        0,
                        null,
                    ),
                    stored.accountId,
                )
            }.fold(
                onSuccess = { Outcome.Success(Unit) },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    Outcome.Failure(
                        AppError.Storage("Account deletion is confirmed, but local cleanup needs retry. Keep this installation."),
                    )
                },
            )
    }
