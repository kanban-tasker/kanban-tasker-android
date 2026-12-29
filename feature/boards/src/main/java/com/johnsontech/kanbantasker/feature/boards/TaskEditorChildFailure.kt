package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError

internal fun TaskEditorUiState.acceptEditorChildFailure(error: AppError): TaskEditorUiState {
    val uncertain = editorChildWriteMayBeUncertain(error)
    return copy(auxiliaryBusy = false, childWriteUncertain = uncertain, failure = error, retryAction = null)
}

private fun editorChildWriteMayBeUncertain(error: AppError): Boolean =
    when (error) {
        is AppError.Network -> true
        is AppError.Unexpected -> true
        is AppError.Conflict -> error.code?.endsWith("_uncertain") == true
        else -> false
    }
