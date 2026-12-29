package com.johnsontech.kanbantasker.core.data

/** Stores pacing deadlines only; never credentials, entitlements, or purchase authority. */
interface AccessCooldownStore {
    suspend fun read(accountId: Int): Long?

    suspend fun write(
        accountId: Int,
        deadlineEpochMillis: Long,
    )
}
