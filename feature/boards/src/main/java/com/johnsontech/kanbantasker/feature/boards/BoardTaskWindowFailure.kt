@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel
import kotlinx.coroutines.delay

/** Recovery sits outside the scrolling card extent; loading an existing window never adds a phantom row. */
@Composable
internal fun BoardTaskWindowFailure(
    window: BoardTaskWindowState,
    retry: () -> Unit,
) {
    val error = window.error ?: return
    var ready by remember(error, window.retryNotBeforeMillis) { mutableStateOf(false) }
    LaunchedEffect(error, window.retryNotBeforeMillis) {
        val remaining = (window.retryNotBeforeMillis - System.nanoTime() / 1_000_000L).coerceAtLeast(0)
        delay(remaining)
        ready = true
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (error is AppError.RateLimited) "Requests are paused briefly." else "Cards could not be refreshed.",
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = retry, enabled = ready && !window.loading) { RecoveryActionLabel("Try again") }
    }
}
