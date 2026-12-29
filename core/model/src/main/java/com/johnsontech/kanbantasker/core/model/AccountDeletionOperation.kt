package com.johnsontech.kanbantasker.core.model

/** Accepted work is not account deletion completion. */
enum class AccountDeletionState {
    PENDING,
    REAUTHORIZATION_REQUIRED,
    RECONCILIATION_REQUIRED,
    COMPLETED,
}

data class AccountDeletionOperation(
    val operationId: String,
    val state: AccountDeletionState,
    val deleted: Boolean,
    val failureCode: String?,
    val retryAfterMillis: Long,
    val statusReceipt: String?,
    val warnings: List<String> = emptyList(),
    val warningCodes: List<String> = emptyList(),
)

data class AccountDeletionRecovery(
    val backend: String,
    val accountId: Int,
    val operationId: String?,
    val statusReceipt: String?,
    val createdAtMillis: Long,
    val retryAtMillis: Long,
    val completion: AccountDeletionResult? = null,
)

sealed interface AccountDeletionStart {
    data class Accepted(
        val operation: AccountDeletionOperation,
    ) : AccountDeletionStart

    data class LegacyCompleted(
        val result: AccountDeletionResult,
    ) : AccountDeletionStart
}
