@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun UnconfirmedActionNotice(
    actionName: String,
    executing: Boolean,
) {
    Column(modifier = Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(actionName, style = MaterialTheme.typography.titleSmall)
        Text(
            if (executing) "Action outcome not confirmed" else "Couldn't confirm this action",
            style = MaterialTheme.typography.labelLarge,
        )
        Text(
            if (executing) {
                "It may still be processing. Check your workspace before trying again. This action won't be repeated automatically."
            } else {
                "Check your workspace before trying again. This action won't be retried automatically."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
