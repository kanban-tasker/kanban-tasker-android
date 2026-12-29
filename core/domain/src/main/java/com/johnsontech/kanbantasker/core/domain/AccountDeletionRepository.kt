package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AccountDeletionOperation
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import com.johnsontech.kanbantasker.core.model.AccountDeletionStart
import kotlinx.coroutines.flow.Flow

interface AccountDeletionRepository {
    val recoveryUpdates: Flow<Unit>

    suspend fun current(): Outcome<AccountDeletionOperation?>

    suspend fun begin(
        confirmation: String,
        appleGrant: String?,
    ): Outcome<AccountDeletionStart>

    suspend fun status(recovery: AccountDeletionRecovery): Outcome<AccountDeletionOperation>

    suspend fun resume(appleGrant: String): Outcome<AccountDeletionOperation>

    suspend fun recovery(): AccountDeletionRecovery?

    suspend fun clearCompleted(recovery: AccountDeletionRecovery): Outcome<Unit>
}

interface DeletedAccountSessionCleaner {
    suspend fun clearIfOwned(accountId: Int): Boolean
}

interface AccountDeletionRecoverySignals {
    val events: Flow<Unit>

    fun requestCheck()
}

/** Implemented by the secure native storage adapter, not by a ViewModel or HTTP adapter. */
interface AccountDeletionRecoveryStore {
    suspend fun read(
        backend: String,
        accountId: Int?,
    ): AccountDeletionRecovery?

    suspend fun write(value: AccountDeletionRecovery)

    suspend fun remove(
        backend: String,
        accountId: Int,
        operationId: String,
    )
}
