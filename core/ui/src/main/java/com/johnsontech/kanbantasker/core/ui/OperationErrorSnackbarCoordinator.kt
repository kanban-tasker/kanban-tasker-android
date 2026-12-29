package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError

/**
 * Owns one immutable error presentation from display through consumption.
 *
 * Consumption runs even when the presenting coroutine is cancelled because its screen leaves
 * composition. The caller must consume only when [AppError] is still the current error.
 */
suspend fun coordinateOperationErrorSnackbar(
    error: AppError,
    showSnackbar: suspend (OperationErrorPresentation) -> Boolean,
    performAction: (OperationErrorAction) -> Unit,
    onConsumed: (AppError) -> Unit,
    hostedCatalog: Boolean = true,
) {
    val presentation = OperationErrorPresentationPolicy.present(error, hostedCatalog)
    try {
        if (showSnackbar(presentation)) performAction(presentation.action)
    } finally {
        onConsumed(error)
    }
}
