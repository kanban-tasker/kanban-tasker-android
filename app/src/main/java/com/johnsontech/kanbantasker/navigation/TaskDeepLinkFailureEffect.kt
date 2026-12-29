@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.navigation

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.johnsontech.kanbantasker.ui.AppTaskDeepLinkFailure

@Composable
internal fun TaskDeepLinkFailureEffect(
    failure: AppTaskDeepLinkFailure?,
    snackbarHostState: SnackbarHostState,
    onConsumed: (AppTaskDeepLinkFailure) -> Unit,
) {
    LaunchedEffect(failure) {
        val notice = failure ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(notice.message, withDismissAction = true, duration = SnackbarDuration.Long)
        // Cancellation during host recreation must leave the notice available to the next host.
        onConsumed(notice)
    }
}
