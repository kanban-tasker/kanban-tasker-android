package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.model.ListConversionRecovery

/** Storage failures must propagate; they never mean that conversion is safe to repeat. */
interface ListConversionRecoveryStore {
    suspend fun read(
        backend: String,
        environment: String,
        accountId: Int,
    ): List<ListConversionRecovery>

    /** Atomically rejects another unresolved operation for the same owned source item. */
    suspend fun prepare(value: ListConversionRecovery)

    suspend fun resolve(value: ListConversionRecovery)

    /** Only confirmed server-side account deletion may purge uncertainty records. */
    suspend fun purgeDeletedAccount(
        backend: String,
        environment: String,
        accountId: Int,
    )
}
