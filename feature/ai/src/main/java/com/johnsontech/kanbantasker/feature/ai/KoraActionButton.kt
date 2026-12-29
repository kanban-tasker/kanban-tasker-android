@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.johnsontech.kanbantasker.core.model.AiConversationAction

@Composable
internal fun ActionButton(
    action: AiConversationAction,
    onAction: (Long) -> Unit,
) {
    val executing = action.status.equals("executing", true)
    if (executing || action.status.equals("execution_unknown", true)) {
        UnconfirmedActionNotice(action.name, executing)
        return
    }
    val pending = action.status.equals("pending", true)
    TextButton(onClick = { onAction(action.id) }, enabled = pending && !action.isAutoApplied) {
        Text(
            when {
                action.isAutoApplied && pending -> "Auto: ${action.name}"
                action.isAutoApplied -> "Auto ${action.status}: ${action.name}"
                else -> action.name
            },
        )
    }
}
