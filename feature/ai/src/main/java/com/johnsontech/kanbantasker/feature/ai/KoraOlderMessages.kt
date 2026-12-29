package com.johnsontech.kanbantasker.feature.ai

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton

internal fun LazyListScope.olderMessages(
    state: KoraUiState,
    actions: KoraActions,
) {
    if (state.current != null && (state.messageCursor != null || state.messageRefreshRequired)) {
        item(key = "older-messages") {
            TextButton(onClick = actions.loadOlderMessages, enabled = !state.busy && !state.messageLoading) {
                Text(if (state.messageRefreshRequired) "Refresh messages" else "Load older messages")
            }
        }
    }
}
