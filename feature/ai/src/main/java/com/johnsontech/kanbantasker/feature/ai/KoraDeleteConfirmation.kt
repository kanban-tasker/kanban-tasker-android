@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
internal fun DeleteConfirmation(
    state: KoraUiState,
    actions: KoraActions,
) {
    state.pendingDelete ?: return
    AlertDialog(
        onDismissRequest = actions.dismissDelete,
        title = { Text("Delete this conversation?") },
        text = { Text("This permanently deletes this stored Kora conversation.") },
        confirmButton = {
            TextButton(onClick = actions.confirmDelete, enabled = !state.deleting) {
                Text(if (state.deleting) "Deleting\u2026" else "Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = actions.dismissDelete, enabled = !state.deleting) { Text("Cancel") }
        },
    )
}
