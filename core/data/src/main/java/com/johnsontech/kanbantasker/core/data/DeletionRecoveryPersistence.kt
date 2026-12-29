package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoveryStore
import com.johnsontech.kanbantasker.core.model.AccountDeletionOperation
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import javax.inject.Inject

internal const val DELETION_RECOVERY_LIFETIME_MILLIS = 7 * 24 * 60 * 60 * 1000L

class DeletionRecoveryPersistence
    @Inject
    constructor(
        private val store: AccountDeletionRecoveryStore,
        environment: EnvironmentConfig,
    ) {
        val backend: String = environment.apiBaseUrl.trimEnd('/')

        suspend fun read(accountId: Int?): AccountDeletionRecovery? = store.read(backend, accountId)

        suspend fun start(accountId: Int): AccountDeletionRecovery {
            check(read(accountId) == null) { "A deletion operation already needs recovery." }
            val recovery = AccountDeletionRecovery(backend, accountId, null, null, System.currentTimeMillis(), 0)
            store.write(recovery)
            return recovery
        }

        suspend fun save(
            accountId: Int,
            operation: AccountDeletionOperation,
        ): AccountDeletionRecovery {
            val current = read(accountId)
            require(current?.operationId == null || current.operationId == operation.operationId)
            if (current?.completion?.deleted == true) return current
            val recovery =
                AccountDeletionRecovery(
                    backend,
                    accountId,
                    operation.operationId,
                    if (operation.deleted) null else operation.statusReceipt ?: current?.statusReceipt,
                    current?.createdAtMillis ?: System.currentTimeMillis(),
                    System.currentTimeMillis() + operation.retryAfterMillis,
                    if (operation.deleted) {
                        AccountDeletionResult(true, "Account deletion completed.", operation.warnings, operation.warningCodes)
                    } else {
                        current?.completion
                    },
                )
            store.write(recovery)
            return recovery
        }

        suspend fun defer(
            recovery: AccountDeletionRecovery,
            delayMillis: Long,
        ) {
            val current = read(recovery.accountId) ?: recovery
            store.write(current.copy(retryAtMillis = System.currentTimeMillis() + delayMillis))
        }

        suspend fun complete(
            operation: AccountDeletionOperation,
            accountId: Int,
        ) {
            require(operation.deleted)
            store.remove(backend, accountId, operation.operationId)
        }
    }
