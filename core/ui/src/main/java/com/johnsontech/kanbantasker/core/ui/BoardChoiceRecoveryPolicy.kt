package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError

internal enum class BoardChoiceRecoveryPolicy { REBASE, RETARGET, MANUAL, FAIL }

internal fun boardChoiceRecovery(
    error: AppError,
    state: BoardChoiceState,
    request: BoardChoiceRead,
    staleRefreshUsed: Boolean,
    retargetUsed: Boolean,
): BoardChoiceRecoveryPolicy {
    val code = (error as? AppError.Conflict)?.code
    return when {
        code == "paging_collection_changed" && !staleRefreshUsed -> BoardChoiceRecoveryPolicy.REBASE
        code == "paging_anchor_missing" && !retargetUsed && canRetargetMissingBoard(state, request) -> BoardChoiceRecoveryPolicy.RETARGET
        code == "paging_anchor_missing" || code == "paging_anchor_unconfirmed" -> BoardChoiceRecoveryPolicy.MANUAL
        else -> BoardChoiceRecoveryPolicy.FAIL
    }
}

internal fun BoardChoiceRead.needsBoardChoiceScopeProof(error: AppError) =
    error is AppError.NotFound && (seek.anchor != null || seek.before != null)
