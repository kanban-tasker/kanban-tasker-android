@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.AccountDeletionState
import kotlinx.coroutines.delay

@Composable
fun DeletionRecoveryNotice(
    state: DeletionRecoveryUiState,
    onCheck: () -> Unit,
    onApple: () -> Unit,
    onDismissForSignIn: () -> Unit,
    appleAvailable: Boolean = true,
) {
    val recovery = state.recovery ?: return
    var now by remember(recovery.retryAtMillis) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(recovery.retryAtMillis) {
        while (now < recovery.retryAtMillis) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val remaining = ((recovery.retryAtMillis - now).coerceAtLeast(0) + 999) / 1000
    val attention = state.operation?.state == AccountDeletionState.REAUTHORIZATION_REQUIRED
    AlertDialog(
        onDismissRequest = {},
        title = { Text(deletionTitle(state)) },
        text = { DeletionRecoveryDetails(state, appleAvailable) },
        confirmButton = {
            TextButton(onClick = onCheck, enabled = !state.busy && remaining == 0L) {
                Text(deletionCheckLabel(state.busy, remaining))
            }
        },
        dismissButton = {
            if (attention && state.signedIn && appleAvailable) {
                TextButton(onClick = onApple, enabled = !state.busy) { Text("Continue with Apple") }
            }
            if (!state.signedIn) TextButton(onClick = onDismissForSignIn) { Text("Sign in") }
        },
    )
}

@Composable
private fun DeletionRecoveryDetails(
    state: DeletionRecoveryUiState,
    appleAvailable: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            when (state.operation?.state) {
                AccountDeletionState.RECONCILIATION_REQUIRED ->
                    "This deletion needs support review. Do not submit another deletion request."
                AccountDeletionState.REAUTHORIZATION_REQUIRED ->
                    if (appleAvailable) {
                        "Fresh Apple authorization is needed to finish the existing deletion."
                    } else {
                        "To finish this deletion, use a device with Apple sign-in enabled for this server."
                    }
                else ->
                    if (state.busy) {
                        "Deleting your account and cloud data. Please wait for confirmation."
                    } else {
                        "Your account deletion is still processing. Your account has not been deleted yet. Check its status below."
                    }
            },
        )
        if (state.busy) Text("Checking deletion status…")
        state.error?.let { Text(it.message) }
        if (!state.signedIn) Text("The saved receipt can check completion. Sign in to the same account if fresh authorization is needed.")
    }
}

private fun deletionTitle(state: DeletionRecoveryUiState): String =
    if (state.busy &&
        state.operation?.state !in
        setOf(
            AccountDeletionState.REAUTHORIZATION_REQUIRED,
            AccountDeletionState.RECONCILIATION_REQUIRED,
        )
    ) {
        "Deleting account…"
    } else {
        "Account deletion"
    }

private fun deletionCheckLabel(
    busy: Boolean,
    remaining: Long,
): String =
    when {
        busy -> "Checking automatically\u2026"
        remaining > 0 -> "Check status (${remaining}s)"
        else -> "Check status"
    }
