@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun AppLockedScreen(
    reason: String,
    retryable: Boolean,
    onRetry: () -> Unit,
    onSignOut: () -> Unit,
    onDownloadWorkspaces: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.CloudOff, contentDescription = null)
        Text(
            text = reason,
            modifier = Modifier.padding(vertical = 16.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (retryable) Button(onClick = onRetry) { Text("Try again") }
        if (onDownloadWorkspaces != null) {
            TextButton(onClick = onDownloadWorkspaces) { Text("Download workspaces on the web") }
        }
        TextButton(onClick = onSignOut) { Text("Sign out") }
    }
}
