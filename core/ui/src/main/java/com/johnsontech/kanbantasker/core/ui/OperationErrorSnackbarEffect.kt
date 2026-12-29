@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.designsystem.LocalHostedCatalog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.johnsontech.kanbantasker.core.common.AppError

/** Shows a loaded-content operation failure once and consumes it after dismissal or action. */
@Composable
fun OperationErrorSnackbarEffect(
    error: AppError?,
    hostState: SnackbarHostState,
    actions: OperationErrorActions,
    onConsumed: (AppError) -> Unit,
) {
    val latestOnConsumed by rememberUpdatedState(onConsumed)
    val commerceVisible = LocalCommerceVisible.current
    val hostedCatalog = LocalHostedCatalog.current
    LaunchedEffect(error, hostState, commerceVisible, hostedCatalog) {
        val capturedError = error ?: return@LaunchedEffect
        val capturedActions = actions
        coordinateOperationErrorSnackbar(
            error = capturedError,
            hostedCatalog = hostedCatalog,
            showSnackbar = { presentation ->
                if (!commerceVisible && presentation.action == OperationErrorAction.VIEW_PLANS) {
                    hostState.showSnackbar("This feature is unavailable on this server.", withDismissAction = true)
                    false
                } else hostState.showSnackbar(
                    message = "${presentation.title}. ${presentation.message}",
                    actionLabel = presentation.actionLabel,
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                ) == SnackbarResult.ActionPerformed
            },
            performAction = { action -> performOperationErrorAction(action, capturedActions) },
            onConsumed = { consumedError -> latestOnConsumed(consumedError) },
        )
    }
}

private fun performOperationErrorAction(
    action: OperationErrorAction,
    callbacks: OperationErrorActions,
) {
    when (action) {
        OperationErrorAction.RETRY -> callbacks.retry()
        OperationErrorAction.VIEW_PLANS -> callbacks.viewPlans()
    }
}
