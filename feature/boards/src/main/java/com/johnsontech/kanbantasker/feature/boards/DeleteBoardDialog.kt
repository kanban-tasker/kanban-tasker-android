@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
internal fun DeleteBoardDialog(
    boardName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete $boardName?") },
        text = { Text("This permanently deletes the board and all its tasks. This cannot be undone.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete board") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
