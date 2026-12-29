package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AccountDeletionOperation
import com.johnsontech.kanbantasker.core.model.AccountDeletionState
import com.johnsontech.kanbantasker.core.network.AccountDeletionOperationWire

private const val MAX_OPERATION_ID_LENGTH = 256
private const val MAX_RECEIPT_LENGTH = 16384
private const val MAX_RETRY_SECONDS = 86400
private const val MILLIS_PER_SECOND = 1000L

internal fun AccountDeletionOperationWire.toOperation(): AccountDeletionOperation {
    val mappedState =
        when (state) {
            "pending" -> AccountDeletionState.PENDING
            "reauthorization_required" -> AccountDeletionState.REAUTHORIZATION_REQUIRED
            "reconciliation_required" -> AccountDeletionState.RECONCILIATION_REQUIRED
            "completed" -> AccountDeletionState.COMPLETED
            else -> error("Unsupported account deletion state.")
        }
    validateIdentityAndReceipt(mappedState)
    return AccountDeletionOperation(
        operationId,
        mappedState,
        deleted,
        failureCode,
        retryAfterSeconds * MILLIS_PER_SECOND,
        statusReceipt,
        warnings,
        warningCodes,
    )
}

private fun AccountDeletionOperationWire.validateIdentityAndReceipt(mappedState: AccountDeletionState) {
    require(operationId.isNotBlank() && operationId.length <= MAX_OPERATION_ID_LENGTH)
    require(deleted == (mappedState == AccountDeletionState.COMPLETED))
    require(retryAfterSeconds in 0..MAX_RETRY_SECONDS)
    require(statusReceipt?.let { it.isNotBlank() && it.length <= MAX_RECEIPT_LENGTH } != false)
    require(statusReceipt != null || mappedState == AccountDeletionState.RECONCILIATION_REQUIRED || deleted)
}
