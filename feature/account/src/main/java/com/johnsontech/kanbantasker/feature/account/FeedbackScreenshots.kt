@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
internal fun FeedbackScreenshots(
    state: FeedbackUiState,
    onPickScreenshots: () -> Unit,
    onAction: (FeedbackAction) -> Unit,
) {
    state.screenshots.forEachIndexed { index, uri ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Screenshot ${index + 1}", Modifier.weight(1f))
            IconButton(
                onClick = { onAction(FeedbackAction.RemoveScreenshot(uri)) },
                enabled = !state.submitting,
            ) {
                Icon(Icons.Outlined.Close, "Remove screenshot ${index + 1}")
            }
        }
    }
    TextButton(onClick = onPickScreenshots, enabled = state.canChooseScreenshots) {
        Text("Choose screenshots (${state.screenshots.size}/${state.maxScreenshots})")
    }
    ScreenshotPrivacyMessage(state)
}

@Composable
private fun ScreenshotPrivacyMessage(state: FeedbackUiState) {
    val message =
        when {
            state.loadingConfig -> "Checking secure screenshot upload availability..."
            state.config?.available != true -> "Screenshot uploads are currently unavailable; text feedback still works."
            else -> "You can attach up to three screenshots. Image metadata is removed before upload."
        }
    Text(message, style = MaterialTheme.typography.bodySmall)
}
